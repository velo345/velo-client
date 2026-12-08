package net.veloclient.velo.vk.boot;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Takes OpenGL out of Essential and the libraries it draws with. The few methods that move pixels get a Vulkan stand-in
 * ({@code VkEssential}); OpenGL texture numbers are handed out by that class too, and looked up again where Essential turns
 * one back into a texture; every other OpenGL call - state the renderer's pipelines carry themselves - becomes nothing.
 */
public final class EssentialPatch {

	private static final Logger LOGGER = LoggerFactory.getLogger("velo-vulkan");
	private static final String STAND_IN = "net/veloclient/velo/vk/VkEssential";
	private static final String GL_TEXTURE = "net/minecraft/class_10868";
	private static final String DEVICE = "com/mojang/blaze3d/systems/GpuDevice";

	private EssentialPatch() {
	}

	/** Rewrites one class; the number of changes. */
	public static int apply(ClassNode target) {
		int changed = 0;
		for (MethodNode method : target.methods) {
			if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
				continue;
			}
			if (replaceBody(target.name, method)) {
				changed++;
				continue;
			}
			changed += rewriteCalls(method);
		}
		return changed;
	}

	/** Methods that are OpenGL from top to bottom. */
	private static boolean replaceBody(String owner, MethodNode method) {
		String key = owner.substring("gg/essential/".length()) + '.' + method.name;
		switch (key) {
			case "util/GpuTextureImpl.copyFrom" -> call(method, "copyFrom", "(Ljava/lang/Object;Ljava/lang/Iterable;)V");
			case "util/GpuTextureImpl.clearColor-EIFkdBU" -> call(method, "clearColor", "(Ljava/lang/Object;I)V");
			case "util/GpuTextureImpl.clearDepth" -> call(method, "clearDepth", "(Ljava/lang/Object;F)V");
			case "util/GpuTextureImpl.readPixelColors" -> call(method, "readPixelColors", "(Ljava/lang/Object;IIII)Ljava/lang/Object;");
			case "util/GpuTextureImpl.readPixelDepths" -> call(method, "readPixelDepths", "(Ljava/lang/Object;IIII)Ljava/nio/FloatBuffer;");
			case "gui/screenshot/image/PixelBufferTexture.upload" -> call(method, "upload", "(Ljava/lang/Object;Ljava/lang/Object;)V");
			case "universal/render/UGpuDeviceImpl.copyBufferToTexture" ->
					call(method, "copyBufferToTexture", "(Ljava/lang/Object;Ljava/lang/Object;IIIILjava/lang/Object;IIIIII)V");
			case "universal/render/UGpuDeviceImpl.clearColor" -> {
				// the area form (the float form calls it): the texture, the area, the colour
				if (!method.desc.contains("RenderArea")) {
					return false;
				}
				call(method, "clearArea", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V");
			}
			case "universal/render/UGpuDeviceImpl.clearDepth" -> {
				if (!method.desc.contains("RenderArea")) {
					return false;
				}
				call(method, "clearDepthArea", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;D)V");
			}
			case "universal/render/UGpuDeviceImpl.withDrawFramebuffer" ->
					call(method, "run", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");
			case "universal/render/UGpuDeviceImpl.createGlTexture" -> asB3dTexture(owner, method);
			case "universal/render/UGpuDeviceImpl$info$1$limits$1.queryMaxTextureSize" ->
					call(method, "maxTextureSize", "(Ljava/lang/Object;Ljava/lang/Object;)I");
			case "universal/render/UGpuDeviceImpl$OpenGL30$2.invoke", "universal/render/UGpuDeviceImpl$OpenGL31$2.invoke",
					"universal/render/UGpuDeviceImpl$ARB_map_buffer_range$2.invoke" -> {
				if (!method.desc.equals("()Ljava/lang/Boolean;")) {
					return false;
				}
				body(method, new FieldInsnNode(Opcodes.GETSTATIC, "java/lang/Boolean", "TRUE", "Ljava/lang/Boolean;"),
						new InsnNode(Opcodes.ARETURN));
			}
			case "universal/render/UGpuFenceImplKt.glFenceSync" ->
					body(method, new InsnNode(Opcodes.LCONST_1), new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Long", "valueOf",
							"(J)Ljava/lang/Long;"), new InsnNode(Opcodes.ARETURN));
			case "universal/render/UGpuFenceImplKt.glClientWaitSync" ->
					body(method, new LdcInsnNode(0x911A), new InsnNode(Opcodes.IRETURN)); // GL_ALREADY_SIGNALED
			case "universal/render/UGpuFenceImplKt.glDeleteSync", "universal/render/FboCacheFix.track", "universal/UGraphics.configureTexture",
					"util/GlDebug.setupDebugOutput", "util/GlDebug.checkGlError" -> body(method, new InsnNode(Opcodes.RETURN));
			case "universal/shader/BlendState$Companion.active" ->
					body(method, new FieldInsnNode(Opcodes.GETSTATIC, "gg/essential/universal/shader/BlendState", "NORMAL",
							"Lgg/essential/universal/shader/BlendState;"), new InsnNode(Opcodes.ARETURN));
			default -> {
				return false;
			}
		}
		return true;
	}

	/** {@code return VkEssential.name(this, args...)}, with Essential's own types passed as Object. */
	private static void call(MethodNode method, String name, String descriptor) {
		InsnList code = new InsnList();
		int slot = 0;
		if ((method.access & Opcodes.ACC_STATIC) == 0) {
			code.add(new VarInsnNode(Opcodes.ALOAD, slot++));
		}
		for (Type argument : Type.getArgumentTypes(method.desc)) {
			code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
			slot += argument.getSize();
		}
		code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, STAND_IN, name, descriptor));
		Type result = Type.getReturnType(method.desc);
		if (result.getSort() == Type.OBJECT && !result.equals(Type.getReturnType(descriptor))) {
			code.add(new TypeInsnNode(Opcodes.CHECKCAST, result.getInternalName()));
		}
		code.add(new InsnNode(result.getOpcode(Opcodes.IRETURN)));
		replace(method, code);
	}

	/** Formats other than the two usual ones are made as raw OpenGL textures: make them Minecraft's way too. */
	private static void asB3dTexture(String owner, MethodNode method) {
		String format = "com/mojang/blaze3d/textures/TextureFormat";
		InsnList code = new InsnList();
		for (int slot = 0; slot <= 3; slot++) {
			code.add(new VarInsnNode(Opcodes.ALOAD, slot));
		}
		code.add(new VarInsnNode(Opcodes.ALOAD, 3));
		code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, STAND_IN, "format", "(Ljava/lang/Object;)L" + format + ";"));
		for (int slot = 4; slot <= 6; slot++) {
			code.add(new VarInsnNode(Opcodes.ILOAD, slot));
		}
		code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, owner, "createB3DTexture",
				method.desc.replace("Impl;III)", "Impl;L" + format + ";III)")));
		code.add(new InsnNode(Opcodes.ARETURN));
		replace(method, code);
	}

	private static void body(MethodNode method, AbstractInsnNode... nodes) {
		InsnList code = new InsnList();
		for (AbstractInsnNode node : nodes) {
			code.add(node);
		}
		replace(method, code);
	}

	private static void replace(MethodNode method, InsnList code) {
		method.instructions = code;
		method.tryCatchBlocks.clear();
		method.localVariables = null;
		method.visibleLocalVariableAnnotations = null;
		method.invisibleLocalVariableAnnotations = null;
	}

	private static int rewriteCalls(MethodNode method) {
		int changed = 0;
		for (AbstractInsnNode node : method.instructions.toArray()) {
			if (!(node instanceof MethodInsnNode call)) {
				continue;
			}
			if (call.owner.equals(GL_TEXTURE) && call.name.equals("method_68427") && call.desc.equals("()I")) {
				// ((GlTexture) texture).getGlId()  ->  VkEssential.id(texture)
				AbstractInsnNode before = call.getPrevious();
				while (before != null && before.getOpcode() < 0) {
					before = before.getPrevious();
				}
				if (before instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST && cast.desc.equals(GL_TEXTURE)) {
					method.instructions.remove(cast);
				}
				call.setOpcode(Opcodes.INVOKESTATIC);
				call.owner = STAND_IN;
				call.name = "id";
				call.desc = "(Ljava/lang/Object;)I";
				changed++;
			} else if (call.owner.equals(DEVICE) && call.name.equals("createTextureView")
					&& call.desc.startsWith("(Lcom/mojang/blaze3d/textures/GpuTexture;)")) {
				// the texture may be the stand-in Essential builds around a texture number
				call.setOpcode(Opcodes.INVOKESTATIC);
				call.owner = STAND_IN;
				call.name = "view";
				call.desc = "(L" + DEVICE + ";" + call.desc.substring(1);
				call.itf = false;
				changed++;
			} else if (openGl(call)) {
				drop(method, call);
				changed++;
			}
		}
		return changed;
	}

	private static boolean openGl(MethodInsnNode call) {
		if (call.getOpcode() != Opcodes.INVOKESTATIC) {
			return false;
		}
		return call.owner.startsWith("org/lwjgl/opengl/") && (call.name.startsWith("gl") || call.name.endsWith("Capabilities"))
				|| call.owner.equals("com/mojang/blaze3d/opengl/GlStateManager") || call.owner.startsWith("org/lwjgl/nanovg/NanoVGGL");
	}

	/** The arguments are taken off the stack and an empty answer is put there instead. */
	private static void drop(MethodNode method, MethodInsnNode call) {
		LOGGER.debug("Essential: {}.{} left out in {}", call.owner.substring(call.owner.lastIndexOf('/') + 1), call.name, method.name);
		InsnList code = new InsnList();
		Type[] arguments = Type.getArgumentTypes(call.desc);
		for (int i = arguments.length - 1; i >= 0; i--) {
			code.add(new InsnNode(arguments[i].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP));
		}
		Type result = Type.getReturnType(call.desc);
		switch (result.getSort()) {
			case Type.VOID -> {
			}
			case Type.LONG -> code.add(new InsnNode(Opcodes.LCONST_0));
			case Type.FLOAT -> code.add(new InsnNode(Opcodes.FCONST_0));
			case Type.DOUBLE -> code.add(new InsnNode(Opcodes.DCONST_0));
			case Type.OBJECT, Type.ARRAY ->
					code.add(result.getClassName().equals("java.lang.String") ? new LdcInsnNode("") : new InsnNode(Opcodes.ACONST_NULL));
			default -> code.add(new InsnNode(Opcodes.ICONST_0));
		}
		method.instructions.insertBefore(call, code);
		method.instructions.remove(call);
	}
}
