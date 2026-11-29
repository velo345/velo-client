#version 330

// Custom Skybox on the far plane (1.21.11, normal depth: cleared to 1): the full-screen triangle at NDC z = 1, so with a
// "less or equal" depth test the sky only lands where nothing was drawn. Otherwise vanilla's screenquad.
out vec2 texCoord;

void main() {
    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    gl_Position = vec4(uv * vec2(2, 2) + vec2(-1, -1), 1, 1);
    texCoord = uv;
}
