#version 330
#extension GL_ARB_separate_shader_objects : require
layout(location = 0) in vec4 alnColor;
layout(location = 1) in vec3 alnPosition;
layout(location = 0) out vec4 fragColor;

// A tiny procedural block-material texture. These are explored block colours,
// not replacement biome colours or a separate resource-pack dependency.
float grain(vec2 p) {
    vec2 k=fract(p*vec2(0.1031,0.1030));
    k+=dot(k,k.yx+33.33);
    return fract((k.x+k.y)*k.x);
}

void main() {
    vec3 base=alnColor.rgb;
    vec3 derivativeNormal=cross(dFdx(alnPosition),dFdy(alnPosition));
    vec3 face=abs(normalize(derivativeNormal+vec3(0.000001)));
    // Top surfaces use XZ; walls project their pattern vertically.
    vec2 uv=face.y>face.x && face.y>face.z ? alnPosition.xz
            : (face.x>face.z ? alnPosition.zy : alnPosition.xy);

    bool water=base.b>base.r*1.22 && base.b>base.g*1.02;
    bool plants=base.g>base.r*1.12 && base.g>base.b*1.02;
    bool stone=abs(base.r-base.g)+abs(base.g-base.b)<0.18;
    bool sand=base.r>base.g*0.97 && base.g>base.b*1.19;

    float coarse=grain(floor(uv*1.7));
    float fine=grain(floor(uv*4.2));
    float roughness=plants?0.22:(water?0.11:(stone?0.13:(sand?0.10:0.14)));
    float pattern=1.0+roughness*(coarse-0.5)+roughness*0.40*(fine-0.5);
    if(plants)pattern-=0.065*step(0.88,grain(floor(uv*0.8+vec2(7.0,3.0))));
    if(stone)pattern-=0.045*step(0.91,grain(floor(uv*0.64+vec2(4.0,9.0))));
    if(water)pattern+=0.07*step(0.78,fract(uv.x*0.34+uv.y*0.13));

    // Shadowed cliffs already receive the directional light and occlusion
    // calculated when the height mesh was built; preserve those gradients.
    fragColor=vec4(clamp(base*pattern,vec3(0.0),vec3(1.0)),alnColor.a);
}
