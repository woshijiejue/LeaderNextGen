#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
out vec3 skyDirection;

void main() {
    // Reconstruct the world ray from the same projection and view used by the terrain.
    vec3 viewRay = (inverse(ProjMat) * vec4(Position.xy, 1.0, 1.0)).xyz;
    skyDirection = inverse(mat3(ModelViewMat)) * viewRay;
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
