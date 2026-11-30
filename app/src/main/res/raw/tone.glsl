// 1-bosqich: dekoder kadrini oddiy teksturaga ko'chirish va yorug'lik / oq balansini tuzatish.
// Yoritish shovqin kamaytirishdan OLDIN bajariladi: shunda keyingi o'rtachalash 8-bitli pog'onalarni tekislaydi.
// SAMPLER makrosi Java tomonda beriladi: samplerExternalOES (dekoder) yoki sampler2D (rasm).
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform SAMPLER uTex;
uniform float uBlack;
uniform float uWhite;
uniform float uGamma;
uniform vec3 uWb;

void main() {
    vec3 c = texture2D(uTex, vUv).rgb;
    c = clamp((c - vec3(uBlack)) / (uWhite - uBlack), 0.0, 1.0);
    c = pow(c, vec3(uGamma));
    c = clamp(c * uWb, 0.0, 1.0);
    gl_FragColor = vec4(c, 1.0);
}
