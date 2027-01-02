#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
out vec3 skyDirection;

void main() {
    // Project directions (w = 0) to clip x, y, w. This drops view-bob translation
    // while keeping the terrain's rotation and FOV, independent of the depth convention.
    mat3 rayProjection = mat3(ProjMat[0].xyw, ProjMat[1].xyw, ProjMat[2].xyw);
    skyDirection = inverse(rayProjection * mat3(ModelViewMat)) * vec3(Position.xy, 1.0);
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
