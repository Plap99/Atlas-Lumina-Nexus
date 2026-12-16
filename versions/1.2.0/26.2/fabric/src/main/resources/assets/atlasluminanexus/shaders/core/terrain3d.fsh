#version 330
#extension GL_ARB_separate_shader_objects : require
layout(location = 0) in vec4 alnColor;
layout(location = 1) in vec3 alnPosition;
layout(location = 0) out vec4 fragColor;

// ALN 1.2.0 - Terreno 3D. La luz, las sombras y la oclusion vienen horneadas
// en la malla (CPU, una vez); aqui solo se agrega textura fina y atmosfera,
// para que funcione bien incluso con graficos integrados.
float grain(vec2 p) {
    vec2 k=fract(p*vec2(0.1031,0.1030));
    k+=dot(k,k.yx+33.33);
    return fract((k.x+k.y)*k.x);
}
// Ruido de valor suave (sin patrones de rayas).
float smoothNoise(vec2 p){
    vec2 i=floor(p),f=fract(p);
    f=f*f*(3.0-2.0*f);
    float a=grain(i),b=grain(i+vec2(1,0)),c=grain(i+vec2(0,1)),d=grain(i+vec2(1,1));
    return mix(mix(a,b,f.x),mix(c,d,f.x),f.y);
}

void main() {
    vec3 base=alnColor.rgb;
    vec3 derivativeNormal=cross(dFdx(alnPosition),dFdy(alnPosition));
    vec3 face=abs(normalize(derivativeNormal+vec3(0.000001)));
    bool topFace=face.y>face.x && face.y>face.z;
    vec2 uv=topFace ? alnPosition.xz : (face.x>face.z ? alnPosition.zy : alnPosition.xy);

    bool water=base.b>base.r*1.22 && base.b>base.g*1.02;
    bool plants=base.g>base.r*1.12 && base.g>base.b*1.02;
    bool stone=abs(base.r-base.g)+abs(base.g-base.b)<0.18;
    bool sand=base.r>base.g*0.97 && base.g>base.b*1.19;

    float pattern=1.0;
    if(water){
        // Ondas suaves y continuas: nada de lineas diagonales.
        pattern+=0.035*(smoothNoise(uv*vec2(0.55,0.30))-0.5)
                +0.020*(smoothNoise(uv*1.3+vec2(4.0,9.0))-0.5);
    }else{
        // Texel de 1/16 de bloque, como las texturas del juego, muy discreto.
        float texel=grain(floor(uv*16.0));
        float block=grain(floor(uv));
        float roughness=plants?0.11:(stone?0.09:(sand?0.05:0.07));
        pattern+=roughness*(texel-0.5)+roughness*0.5*(block-0.5);
        if(plants)pattern+=0.06*(smoothNoise(uv*0.45)-0.5);
    }
    vec3 color=base*pattern;

    // Perspectiva aerea: lo bajo y lejano se funde un poco con el cielo.
    float haze=clamp((96.0-alnPosition.y)/320.0,0.0,0.10);
    color=mix(color,vec3(0.63,0.73,0.86),haze);

    fragColor=vec4(clamp(color,vec3(0.0),vec3(1.0)),alnColor.a);
}
