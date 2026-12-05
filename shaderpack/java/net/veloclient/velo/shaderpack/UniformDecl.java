package net.veloclient.velo.shaderpack;

/**
 * One member of the {@code VeloPackUniforms} std140 block.
 *
 * @param name        uniform name as the pack uses it (also the block member name)
 * @param glslType    the type the program declared (may differ from {@link PackUniforms#type(String)}; convert on write)
 * @param arrayLength element count, 0 = not an array
 * @param offset      std140 byte offset inside the block
 */
public record UniformDecl(String name, String glslType, int arrayLength, int offset) {
}
