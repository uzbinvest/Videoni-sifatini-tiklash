// Fazoviy shovqin kamaytirish: yorqinlik bo'yicha chegaralarni saqlaydigan (bilateral) filtr.
// Rang shovqini yorqinlik shovqinidan kuchliroq tekislanadi.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uPx;       // bitta piksel o'lchami
uniform float uSigmaY;  // yorqinlik bo'yicha bardosh
uniform float uSigmaC;  // rang bo'yicha bardosh

const vec3 W = vec3(0.299, 0.587, 0.114);

void main() {
    vec3 c = texture2D(uTex, vUv).rgb;
    // tayanch qiymat: markaziy piksel o'zi shovqinli bo'lishi mumkin, shuning uchun yaqin qo'shnilar bilan o'rtachasi olinadi
    vec3 m = (c * 2.0
            + texture2D(uTex, vUv + vec2(uPx.x, 0.0)).rgb + texture2D(uTex, vUv - vec2(uPx.x, 0.0)).rgb
            + texture2D(uTex, vUv + vec2(0.0, uPx.y)).rgb + texture2D(uTex, vUv - vec2(0.0, uPx.y)).rgb) / 6.0;
    float y0 = dot(m, W);
    vec2 c0 = vec2(m.b - y0, m.r - y0);
    float ky = 0.5 / (uSigmaY * uSigmaY);
    float kc = 0.5 / (uSigmaC * uSigmaC);
    float sy = 0.0;
    float wy = 0.0;
    vec2 sc = vec2(0.0);
    float wc = 0.0;
    for (int i = -2; i <= 2; i++) {
        for (int j = -2; j <= 2; j++) {
            vec2 o = vec2(float(i), float(j));
            vec3 s = texture2D(uTex, vUv + o * uPx * 1.5).rgb;
            float y = dot(s, W);
            vec2 cc = vec2(s.b - y, s.r - y);
            float d = y - y0;
            float sp = exp(-dot(o, o) * 0.16);
            float a = sp * exp(-d * d * ky);
            sy += y * a;
            wy += a;
            vec2 dc = cc - c0;
            float b = sp * exp(-d * d * kc - dot(dc, dc) * kc * 0.25);
            sc += cc * b;
            wc += b;
        }
    }
    float yy = (sy + y0 * 0.02) / (wy + 0.02);
    vec2 cc = (sc + c0 * 0.02) / (wc + 0.02);
    float r = yy + cc.y;
    float bl = yy + cc.x;
    float g = (yy - 0.299 * r - 0.114 * bl) / 0.587;
    gl_FragColor = vec4(clamp(vec3(r, g, bl), 0.0, 1.0), 1.0);
}
