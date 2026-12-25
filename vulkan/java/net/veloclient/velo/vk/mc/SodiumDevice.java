package net.veloclient.velo.vk.mc;

import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.gl.functions.DeviceFunctions;
import net.veloclient.velo.vk.VkSodium;
import org.lwjgl.opengl.GLCapabilities;

/** Sodium's device, on the Vulkan renderer. */
public final class SodiumDevice implements RenderDevice {

	private final VkGpuDevice device;
	private final SodiumCommands commands;

	public SodiumDevice(VkGpuDevice device) {
		this.device = device;
		this.commands = new SodiumCommands(device);
	}

	@Override
	public CommandList createCommandList() {
		return commands;
	}

	@Override
	public void makeActive() {
	}

	@Override
	public void makeInactive() {
	}

	@Override
	public GLCapabilities getCapabilities() {
		return VkSodium.capabilities();
	}

	@Override
	public DeviceFunctions getDeviceFunctions() {
		return null; // only for persistent mapping, which Sodium is told isn't there
	}

	@Override
	public int getSubTexelPrecisionBits() {
		return device.core.limits.subTexelPrecisionBits();
	}
}
