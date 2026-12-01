// Fazoviy shovqin filtri: chegaralarni saqlaydigan "a-trous" bosqichi. Bir necha marta, har safar kattaroq
// qadam (uStep = 1, 2, 4, 8 piksel) bilan qo'llanadi - shunda yirik donali shovqin ham tekislanadi.
// Rang shovqini yorqinlik shovqinidan kuchliroq tekislanadi. Ko'p kadr jamlangan (alfa katta) joylar kamroq silliqlanadi.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uPx;       // bitta piksel o'lchami
uniform float uStep;    // namunalar orasidagi qadam (piksel)
uniform float uSigmaY;  // yorqinlik bo'yicha bardosh
uniform float uSigmaC;  // rang bo'yicha bardosh
uniform float uRef;     // tayanch qiymatni qo'shnilar bilan aralashtirish ulushi (0..1)

const vec3 W = vec3(0.299, 0.587, 0.114);

void main() {
    vec4 cc4 = texture2D(uTex, vUv);
    vec3 c = cc4.rgb;
    // tayanch qiymat: birinchi bosqichda markaziy piksel o'zi shovqinli, shuning uchun u yaqin qo'shnilar bilan
    // qisman o'rtachalanadi (uRef); keyingi bosqichlarda markazning o'zi olinadi - aks holda mayda detallar yo'qoladi
    vec3 m = c;
    if (uRef > 0.001) {
        vec3 nb = (c * 2.0
                + texture2D(uTex, vUv + vec2(uPx.x, 0.0)).rgb + texture2D(uTex, vUv - vec2(uPx.x, 0.0)).rgb
                + texture2D(uTex, vUv + vec2(0.0, uPx.y)).rgb + texture2D(uTex, vUv - vec2(0.0, uPx.y)).rgb) / 6.0;
        m = mix(c, nb, uRef);
    }
    float y0 = dot(m, W);
    vec2 c0 = vec2(m.b - y0, m.r - y0);
    // jamlangan kadrlar soni n bo'lsa, qolgan shovqin taxminan 1/sqrt(n) marta kichik
    float n = max(cc4.a * 8.0, 1.0);
    float adapt = max(inversesqrt(n), 0.4);
    float sy2 = uSigmaY * adapt;
    float sc2 = uSigmaC * (0.5 + 0.5 * adapt);   // rang shovqini doim kuchliroq tekislanadi
    float ky = 0.5 / (sy2 * sy2);
    float kc = 0.5 / (sc2 * sc2);
    float sy = 0.0;
    float wy = 0.0;
    vec2 sc = vec2(0.0);
    float wc = 0.0;
    for (int i = -2; i <= 2; i++) {
        for (int j = -2; j <= 2; j++) {
            vec2 o = vec2(float(i), float(j));
            vec3 s = texture2D(uTex, vUv + o * uPx * uStep).rgb;
            float y = dot(s, W);
            vec2 cr = vec2(s.b - y, s.r - y);
            float d = y - y0;
            float sp = exp(-dot(o, o) * 0.30);
            float a = sp * exp(-d * d * ky);
            sy += y * a;
            wy += a;
            vec2 dc = cr - c0;
            float b = sp * exp(-d * d * kc - dot(dc, dc) * kc * 0.25);
            sc += cr * b;
            wc += b;
        }
    }
    float yy = (sy + y0 * 0.02) / (wy + 0.02);
    vec2 cf = (sc + c0 * 0.02) / (wc + 0.02);
    float r = yy + cf.y;
    float bl = yy + cf.x;
    float g = (yy - 0.299 * r - 0.114 * bl) / 0.587;
    gl_FragColor = vec4(clamp(vec3(r, g, bl), 0.0, 1.0), cc4.a);
}
