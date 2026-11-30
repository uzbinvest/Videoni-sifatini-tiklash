attribute vec4 aPos;
attribute vec2 aUv;
uniform mat4 uTexMatrix;
varying vec2 vUv;

void main() {
    gl_Position = aPos;
    vUv = (uTexMatrix * vec4(aUv, 0.0, 1.0)).xy;
}
