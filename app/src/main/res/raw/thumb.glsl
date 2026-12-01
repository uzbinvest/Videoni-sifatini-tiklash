// Harakatni baholash uchun kadrning kichraytirilgan yorqinlik nusxasi (uF marta kichik, quti filtri).
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uPx;
uniform float uF;

const vec3 W = vec3(0.299, 0.587, 0.114);

void main() {
    float s = 0.0;
    for (int i = 0; i < 4; i++) {
        for (int j = 0; j < 4; j++) {
            vec2 o = (vec2(float(i), float(j)) - 1.5) * 0.25 * uF;
            s += dot(texture2D(uTex, vUv + o * uPx).rgb, W);
        }
    }
    gl_FragColor = vec4(vec3(s / 16.0), 1.0);
}
