package net.veloclient.velo.vk.mixin;

import java.util.List;
import java.util.Set;

import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.vk.boot.EssentialPatch;
import net.veloclient.velo.vk.boot.EssentialSupport;
import net.veloclient.velo.vk.boot.VkChoice;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Applies the Vulkan mixins only when this start is to use Vulkan, and redirects the OpenGL / GL-context calls of a few classes into
 * {@code VkBoot} after every mod's mixins are in - so another mod's calls in those classes are redirected too.
 */
public final class VkMixinPlugin implements IMixinConfigPlugin {

	private static final Logger LOGGER = LoggerFactory.getLogger("velo-vulkan");
	private static final String BOOT = "net/veloclient/velo/vk/VkBoot";
	private static final String DEVICE = "Lcom/mojang/blaze3d/systems/GpuDevice;";
	private static final String SODIUM = "net/veloclient/velo/vk/VkSodium";
	private static final String SODIUM_GL_DEVICE = "net/caffeinemc/mods/sodium/client/gl/device/GLRenderDevice";

	private boolean on;

	@Override
	public void onLoad(String mixinPackage) {
		on = VkChoice.wanted();
		if (on && System.getProperty("org.lwjgl.system.stackSize") == null) {
			// NVIDIA's extension list overflows LWJGL's default 64 KB stack while the device is created
			System.setProperty("org.lwjgl.system.stackSize", "512");
		}
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (mixinClassName.endsWith(".RedirectEssentialMixin")) {
			return on && EssentialSupport.on();
		}
		return on && (!mixinClassName.contains(".mixin.sodium.") || FabricLoader.getInstance().isModLoaded("sodium"));
	}

	@Override
	public void postApply(String targetClassName, ClassNode target, String mixinClassName, IMixinInfo mixinInfo) {
		String marker = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
		if (!marker.startsWith("Redirect")) {
			return;
		}
		if (marker.equals("RedirectEssentialMixin")) {
			// the card or driver was refused after all: leave Essential's OpenGL alone
			if (!Boolean.getBoolean("velo.vulkan.refused")) {
				LOGGER.info("Vulkan: redirected {} calls in {}", EssentialPatch.apply(target), targetClassName);
			}
			return;
		}
		int changed = 0;
		for (MethodNode method : target.methods) {
			TypeInsnNode glBackend = null;
			for (AbstractInsnNode node : method.instructions.toArray()) {
				if (node.getOpcode() == Opcodes.NEW && method.name.equals("initRenderer")) {
					glBackend = (TypeInsnNode) node;
				}
				if (!(node instanceof MethodInsnNode call)) {
					continue;
				}
				if (glBackend != null && call.getOpcode() == Opcodes.INVOKESPECIAL && call.name.equals("<init>")
						&& call.owner.equals(glBackend.desc) && call.desc.startsWith("(JIZ")) {
					// new GlBackend(...)  ->  VkBoot.createDevice(...)
					method.instructions.remove(glBackend.getNext()); // DUP
					method.instructions.remove(glBackend);
					call.setOpcode(Opcodes.INVOKESTATIC);
					call.owner = BOOT;
					call.name = "createDevice";
					call.desc = call.desc.substring(0, call.desc.length() - 1) + DEVICE;
					glBackend = null;
					changed++;
					continue;
				}
				if (call.getOpcode() == Opcodes.INVOKESPECIAL && call.name.equals("<init>") && call.owner.equals(SODIUM_GL_DEVICE)
						&& method.name.equals("<clinit>")) {
					// new GLRenderDevice()  ->  VkSodium.createRenderDevice()
					AbstractInsnNode dup = call.getPrevious();
					if (dup != null && dup.getOpcode() == Opcodes.DUP) {
						method.instructions.remove(dup.getPrevious()); // NEW
						method.instructions.remove(dup);
						call.setOpcode(Opcodes.INVOKESTATIC);
						call.owner = SODIUM;
						call.name = "createRenderDevice";
						call.desc = "()Lnet/caffeinemc/mods/sodium/client/gl/device/RenderDevice;";
						changed++;
					}
					continue;
				}
				if (call.getOpcode() != Opcodes.INVOKESTATIC) {
					continue;
				}
				if (call.owner.equals("org/lwjgl/opengl/GL20C") && call.name.equals("glGenBuffers") && call.desc.equals("()I")) {
					call.owner = SODIUM;
					call.name = "genBuffer";
					changed++;
					continue;
				}
				if (call.owner.equals("org/lwjgl/opengl/GL") && call.name.equals("getCapabilities") && marker.equals("RedirectSodiumConfigMixin")) {
					call.owner = SODIUM;
					call.name = "capabilities";
					changed++;
					continue;
				}
				String replacement = replacement(call.owner, call.name);
				if (replacement != null) {
					call.owner = BOOT;
					call.name = replacement;
					changed++;
				}
			}
		}
		LOGGER.info("Vulkan: redirected {} calls in {}", changed, targetClassName);
	}

	private static String replacement(String owner, String name) {
		return switch (owner) {
			case "org/lwjgl/glfw/GLFW" -> switch (name) {
				case "glfwCreateWindow" -> "createWindow";
				case "glfwSwapInterval" -> "swapInterval";
				case "glfwSwapBuffers" -> "swapBuffers";
				default -> null;
			};
			case "com/mojang/blaze3d/opengl/GlStateManager" -> name.equals("_glBindFramebuffer") ? "bindFramebuffer" : null;
			case "org/lwjgl/opengl/GL11" -> switch (name) {
				case "glEnable", "glDisable", "glScissor" -> name;
				default -> null;
			};
			case "org/lwjgl/opengl/GL32C" -> switch (name) {
				case "glFenceSync", "glClientWaitSync", "glDeleteSync" -> name;
				default -> null;
			};
			default -> null;
		};
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
