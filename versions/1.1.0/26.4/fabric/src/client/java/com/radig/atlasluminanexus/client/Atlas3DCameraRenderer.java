package com.radig.atlasluminanexus.client;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.resources.Identifier;
import com.radig.atlasluminanexus.mixin.AtlasPictureInPictureAccessor;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;

/** A second, GPU-driven orthographic 3D camera inside the world map GUI. */
public final class Atlas3DCameraRenderer extends PictureInPictureRenderer<Atlas3DRenderState> {
    private static final Identifier TERRAIN = Identifier.fromNamespaceAndPath("atlasluminanexus", "core/terrain3d");
    private static final RenderPipeline PIPELINE=RenderPipelines.dynamicPipeline(
            TERRAIN, "ALN 3D terrain", id -> RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                    .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                    .withLocation(id)
                    .withVertexShader(TERRAIN).withFragmentShader(TERRAIN)
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                    .withColorTargetState(ColorTargetState.DEFAULT)
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .withCull(false)
                    .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL,true))
                    .build());

    private final ProjectionMatrixBuffer projectionBuffer=new ProjectionMatrixBuffer("ALN 3D camera projection");
    private final Matrix4f projection=new Matrix4f();
    private GpuBuffer vertices;
    private Atlas3DMeshBuilder.Mesh uploaded;

    @Override public Class<Atlas3DRenderState> getRenderStateClass(){return Atlas3DRenderState.class;}
    @Override protected String getTextureLabel(){return "Atlas Lumina 3D terrain";}

    @Override protected void renderToTexture(Atlas3DRenderState state,PoseStack ignored,
                                             SubmitNodeCollector unused){
        RenderSystem.assertOnRenderThread();
        Atlas3DMeshBuilder.Mesh mesh=state.mesh();
        if(mesh==null||mesh.vertices()==0)return;
        if(mesh!=uploaded){
            ByteBuffer bytes=MemoryUtil.memAlloc(mesh.bytes().length);
            try{
                bytes.put(mesh.bytes()).flip();
                GpuBuffer replacement=RenderSystem.getDevice().createBuffer(
                        ()->"ALN 3D heightfield",GpuBuffer.USAGE_VERTEX,bytes);
                if(vertices!=null)vertices.close();
                vertices=replacement;uploaded=mesh;
            }finally{MemoryUtil.memFree(bytes);}
        }
        if(vertices==null)return;

        float halfWidth=(float)((state.right()-state.left())/(2*state.pixelsPerBlock()));
        float halfHeight=(float)((state.bottom()-state.top())/(2*state.pixelsPerBlock()));
        projection.setOrtho(-halfWidth,halfWidth,-halfHeight,halfHeight,-8192,8192,
                RenderSystem.getDevice().getDeviceInfo().isZZeroToOne());
        var before=RenderSystem.getProjectionMatrixBuffer();
        var beforeType=RenderSystem.getProjectionType();
        RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection),ProjectionType.ORTHOGRAPHIC);
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                ()->"ALN 3D camera",RenderPassLayouts.COLOR_DEPTH,
                ((AtlasPictureInPictureAccessor)(Object)this).aln$colorView(),
                Optional.empty(),((AtlasPictureInPictureAccessor)(Object)this).aln$depthView(),OptionalDouble.of(1))){
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE,RenderPassLayouts.COLOR_DEPTH.subpass(0)));
            RenderSystem.bindDefaultUniforms(pass);
            // The mesh origin is subtracted during extraction; only the
            // camera matrix changes as the player pans, zooms and rotates.
            Matrix4f model=new Matrix4f().rotateX((float)state.pitch())
                    .rotateY((float)-state.yaw())
                    .translate((float)(mesh.originX()-state.centerX()),
                            (float)-state.centerY(),
                            (float)(mesh.originZ()-state.centerZ()));
            pass.setUniform("DynamicTransforms",RenderSystem.getDynamicUniforms().writeTransform(
                    model,new Vector4f(1,1,1,1),new Vector3f(),new Matrix4f()));
            pass.setVertexBuffer(0,vertices.slice());
            pass.draw(mesh.vertices(),1,0,0);
        }finally{
            RenderSystem.setProjectionMatrix(before,beforeType);
        }
    }

    @Override public void close(){
        if(vertices!=null){vertices.close();vertices=null;}
        uploaded=null;
        projectionBuffer.close();
        super.close();
    }
}
