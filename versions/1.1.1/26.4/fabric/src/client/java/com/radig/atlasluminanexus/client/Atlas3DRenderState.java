package com.radig.atlasluminanexus.client;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

/** Immutable GUI-to-render-thread command for ALN's experimental 3D camera. */
public record Atlas3DRenderState(int left,int top,int right,int bottom,
                                 double centerX,double centerY,double centerZ,
                                 double yaw,double pitch,double pixelsPerBlock,
                                 Atlas3DMeshBuilder.Mesh mesh)
        implements PictureInPictureRenderState {
    @Override public int x0(){return left;}
    @Override public int y0(){return top;}
    @Override public int x1(){return right;}
    @Override public int y1(){return bottom;}
    @Override public float scale(){return 1.0f;}
    @Override public ScreenRectangle scissorArea(){return null;}
    @Override public ScreenRectangle bounds(){return new ScreenRectangle(left,top,right-left,bottom-top);}
}
