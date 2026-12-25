# Calls that need an OpenGL context, outside the replaced backend (1.21.11, scanned 2026-11-29)

What a Vulkan window has to deal with (everything else below is only reached through the GL backend):
- Minecraft: RenderSystem.flipFrame (glfwSwapBuffers) and Window.setVsync (glfwSwapInterval). The client/gl managers,
  ShaderProgram, CompiledShader, DebugLabelManager, GlTexture/GlTextureView belong to the GL device we don't create.
- Sodium: GlContextInfo, NvidiaWorkarounds, context-creation RenderSystemMixin, SodiumConfigBuilder (capability query),
  MinecraftMixin (GL fence every frame), ShaderChunkRenderer.begin + DefaultShaderInterface (the terrain port itself).
- ImmediatelyFast: two framebuffer mixins (turn off with the mod's config or a Velo gate).
- EntityCulling / WaveyCapes: only their own settings screen (CottonClientScreen, Scissors).
- Velo: LowLatencyModule.waitForGpu, SkyboxModule.glClipControl, Keys.setSwapInterval.
- Also grep for raw LWJGL use by mods added later; the runtime guard (name the caller of a context-less call) catches them.


## Minecraft (outside blaze3d/opengl and client/gl/Gl*): 14 classes
- `com/mojang/blaze3d/systems/RenderSystem`: flipFrame[GLFW.glfwSwapBuffers]
- `net/minecraft/client/gl/BufferManager$ARBBufferManager`: createBuffer[mc:GlStateManager.incrementTrackedBuffers, ARBDirectStateAccess.glCreateBuffers]; setBufferData[mc:GlConst.bufferUsageToGlEnum, ARBDirectStateAccess.glNamedBufferData]; setBufferSubData[ARBDirectStateAccess.glNamedBufferSubData]; setBufferStorage[mc:GlConst.bufferUsageToGlFlag, ARBDirectStateAccess.glNamedBufferStorage]; mapBufferRange[ARBDirectStateAccess.glMapNamedBufferRange]; unmapBuffer[ARBDirectStateAccess.glUnmapNamedBuffer]; createFramebuffer[ARBDirectStateAccess.glCreateFramebuffers]; setupFramebuffer[ARBDirectStateAccess.glNamedFramebufferTexture, mc:GlStateManager._glBindFramebuffer] …
- `net/minecraft/client/gl/BufferManager$DefaultBufferManager`: createBuffer[mc:GlStateManager._glGenBuffers]; setBufferData[mc:GlStateManager._glBindBuffer, mc:GlConst.bufferUsageToGlEnum, mc:GlStateManager._glBufferData]; setBufferSubData[mc:GlStateManager._glBindBuffer, mc:GlStateManager._glBufferSubData]; setBufferStorage[mc:GlStateManager._glBindBuffer, mc:GlConst.bufferUsageToGlFlag, ARBBufferStorage.glBufferStorage]; mapBufferRange[mc:GlStateManager._glBindBuffer, mc:GlStateManager._glMapBufferRange]; unmapBuffer[mc:GlStateManager._glBindBuffer, mc:GlStateManager._glUnmapBuffer]; flushMappedBufferRange[mc:GlStateManager._glBindBuffer, GL30.glFlushMappedBufferRange]; copyBufferSubData[mc:GlStateManager._glBindBuffer, GL31.glCopyBufferSubData] …
- `net/minecraft/client/gl/CompiledShader`: close[mc:GlStateManager.glDeleteShader]
- `net/minecraft/client/gl/DebugLabelManager$EXTDebugLabelManager`: labelGlGpuBuffer[EXTDebugLabel.glLabelObjectEXT]; labelGlTexture[EXTDebugLabel.glLabelObjectEXT]; labelCompiledShader[EXTDebugLabel.glLabelObjectEXT]; labelShaderProgram[EXTDebugLabel.glLabelObjectEXT]; labelAllocatedBuffer[EXTDebugLabel.glLabelObjectEXT]
- `net/minecraft/client/gl/DebugLabelManager$KHRDebugLabelManager`: None[GL11.glGetInteger]; labelGlGpuBuffer[KHRDebug.glObjectLabel]; labelGlTexture[KHRDebug.glObjectLabel]; labelCompiledShader[KHRDebug.glObjectLabel]; labelShaderProgram[KHRDebug.glObjectLabel]; labelAllocatedBuffer[KHRDebug.glObjectLabel]; pushDebugGroup[KHRDebug.glPushDebugGroup]; popDebugGroup[KHRDebug.glPopDebugGroup]
- `net/minecraft/client/gl/GpuBufferManager$ARBGpuBufferManager`: mapBufferRange[mc:GlStateManager.clearGlErrors, mc:GlStateManager._getError]
- `net/minecraft/client/gl/GpuBufferManager$DirectGpuBufferManager`: mapBufferRange[mc:GlStateManager.clearGlErrors, mc:GlStateManager._getError]
- `net/minecraft/client/gl/ShaderProgram`: None[mc:GlStateManager.glCreateProgram, mc:GlStateManager._glBindAttribLocation, mc:GlStateManager.glAttachShader, mc:GlStateManager.glLinkProgram, mc:GlStateManager.glGetProgrami, mc:GlStateManager.glGetProgramInfoLog]; set[GL31.glGetUniformBlockIndex, GL31.glUniformBlockBinding, mc:GlStateManager._glGetUniformLocation, mc:GlStateManager.glGetProgrami, GL31.glGetActiveUniformBlockName]; close[mc:GlStateManager.glDeleteProgram]
- `net/minecraft/client/gl/VertexBufferManager$ARBVertexBufferManager`: None[mc:GlStateManager._getString]; setupBuffer[mc:GlStateManager._glGenVertexArrays, mc:GlStateManager._glBindVertexArray, mc:GlStateManager._enableVertexAttribArray, mc:GlConst.toGl, ARBVertexAttribBinding.glVertexAttribFormat, ARBVertexAttribBinding.glVertexAttribIFormat …]
- `net/minecraft/client/gl/VertexBufferManager$DefaultVertexBufferManager`: setupBuffer[mc:GlStateManager._glGenVertexArrays, mc:GlStateManager._glBindVertexArray, mc:GlStateManager._glBindBuffer, mc:GlStateManager._enableVertexAttribArray, mc:GlConst.toGl, mc:GlStateManager._vertexAttribPointer …]
- `net/minecraft/client/texture/GlTexture`: free[mc:GlStateManager._deleteTexture, mc:GlStateManager._glDeleteFramebuffers]
- `net/minecraft/client/texture/GlTextureView`: close[mc:GlStateManager._glDeleteFramebuffers]
- `net/minecraft/client/util/Window`: setVsync[GLFW.glfwSwapInterval]

## Sodium (outside its client/gl layer): 7 classes
- `net/caffeinemc/mods/sodium/client/compatibility/environment/GlContextInfo`: create[GL11C.glGetString]
- `net/caffeinemc/mods/sodium/client/compatibility/workarounds/nvidia/NvidiaWorkarounds`: applyContextChanges$Windows[GL.getCapabilities, GL32C.glEnable]
- `net/caffeinemc/mods/sodium/client/gui/SodiumConfigBuilder`: lambda$buildNoErrorContextOption$49[GL.getCapabilities]
- `net/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer`: begin[mc:GlStateManager._viewport, mc:GlStateManager._glBindFramebuffer]
- `net/caffeinemc/mods/sodium/client/render/chunk/shader/DefaultShaderInterface`: bindTexture[mc:GlStateManager._activeTexture, mc:GlStateManager._bindTexture, mc:GlStateManager._texParameter, GL33C.glBindSampler]
- `net/caffeinemc/mods/sodium/mixin/core/MinecraftMixin`: preRender[GL32C.glClientWaitSync, GL32C.glDeleteSync]; postRender[GL32C.glFenceSync]
- `net/caffeinemc/mods/sodium/mixin/workarounds/context_creation/RenderSystemMixin`: postContextReady[WGL.wglGetCurrentContext]; preSwapBuffers[WGL.wglGetCurrentContext]

## ImmediatelyFast: 2 classes
- `net/raphimc/immediatelyfast/injection/mixins/avoid_redundant_framebuffer_switching/MixinGlCommandEncoder`: unbindFramebufferBeforePresenting[mc:GlStateManager._glBindFramebuffer]
- `net/raphimc/immediatelyfast/injection/mixins/avoid_redundant_framebuffer_switching/MixinRenderSystem`: unbindFramebufferBeforeSwappingBuffers[mc:GlStateManager._glBindFramebuffer]

## EntityCulling: 2 classes
- `dev/tr7zw/trender/gui/client/CottonClientScreen`: paint[GL11.glEnable, GL11.glDisable]
- `dev/tr7zw/trender/gui/client/Scissors`: refreshScissors[GL11.glScissor]

## WaveyCapes: 2 classes
- `dev/tr7zw/trender/gui/client/CottonClientScreen`: paint[GL11.glEnable, GL11.glDisable]
- `dev/tr7zw/trender/gui/client/Scissors`: refreshScissors[GL11.glScissor]

## Velo (1.21.11): 3 classes
- `net/veloclient/velo/client/modules/performance/LowLatencyModule`: waitForGpu[GL.getCapabilities, GL32C.glFenceSync, GL32C.glClientWaitSync, GL32C.glDeleteSync]
- `net/veloclient/velo/client/modules/rendering/SkyboxModule`: glClipControl[GL.getCapabilities]
- `net/veloclient/velo/client/util/Keys`: setSwapInterval[GLFW.glfwGetCurrentContext, GLFW.glfwSwapInterval]
