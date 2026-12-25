package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.11 && <26.1 {
/** Rewind Studio: model parts by the same names on every version, for poses. */
@Mixin(net.minecraft.client.model.ModelPart.class)
public abstract class StudioPartMixin implements net.veloclient.velo.devbuild.rewind.StudioPart {

	@org.spongepowered.asm.mixin.Shadow
	public float originX;
	@org.spongepowered.asm.mixin.Shadow
	public float originY;
	@org.spongepowered.asm.mixin.Shadow
	public float originZ;
	@org.spongepowered.asm.mixin.Shadow
	public float pitch;
	@org.spongepowered.asm.mixin.Shadow
	public float yaw;
	@org.spongepowered.asm.mixin.Shadow
	public float roll;
	@org.spongepowered.asm.mixin.Shadow
	public float xScale;
	@org.spongepowered.asm.mixin.Shadow
	public float yScale;
	@org.spongepowered.asm.mixin.Shadow
	public float zScale;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private java.util.List<net.minecraft.client.model.ModelPart.Cuboid> cuboids;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private java.util.Map<String, net.minecraft.client.model.ModelPart> children;

	@org.spongepowered.asm.mixin.Shadow
	public abstract void resetTransform();

	@Override
	public void velo$get(float[] v) {
		v[0] = this.originX;
		v[1] = this.originY;
		v[2] = this.originZ;
		v[3] = this.pitch;
		v[4] = this.yaw;
		v[5] = this.roll;
		v[6] = this.xScale;
		v[7] = this.yScale;
		v[8] = this.zScale;
	}

	@Override
	public void velo$set(float[] v) {
		this.originX = v[0];
		this.originY = v[1];
		this.originZ = v[2];
		this.pitch = v[3];
		this.yaw = v[4];
		this.roll = v[5];
		this.xScale = v[6];
		this.yScale = v[7];
		this.zScale = v[8];
	}

	@Override
	public void velo$rest() {
		this.resetTransform();
	}

	@Override
	public java.util.Map<String, ?> velo$inside() {
		return this.children;
	}

	@Override
	public float[] velo$boxes() {
		float[] out = new float[this.cuboids.size() * 6];
		int i = 0;
		for (var c : this.cuboids) {
			out[i++] = c.minX;
			out[i++] = c.minY;
			out[i++] = c.minZ;
			out[i++] = c.maxX;
			out[i++] = c.maxY;
			out[i++] = c.maxZ;
		}
		return out;
	}

	@Override
	public float[] velo$front() {
		float[] out = null;
		float most = 0;
		for (var c : this.cuboids) {
			float size = (c.maxX - c.minX) * (c.maxY - c.minY);
			for (var q : c.sides) {
				if (size > most && q.direction().z() < -0.9f) {
					most = size;
					out = new float[] {9, 9, -9, -9};
					for (var v : q.vertices()) {
						out[0] = Math.min(out[0], v.u());
						out[1] = Math.min(out[1], v.v());
						out[2] = Math.max(out[2], v.u());
						out[3] = Math.max(out[3], v.v());
					}
				}
			}
		}
		return out;
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioPartMixin {
}
*///?} else {
/*@Mixin(net.minecraft.client.model.geom.ModelPart.class)
public abstract class StudioPartMixin implements net.veloclient.velo.devbuild.rewind.StudioPart {

	@org.spongepowered.asm.mixin.Shadow
	public float x;
	@org.spongepowered.asm.mixin.Shadow
	public float y;
	@org.spongepowered.asm.mixin.Shadow
	public float z;
	@org.spongepowered.asm.mixin.Shadow
	public float xRot;
	@org.spongepowered.asm.mixin.Shadow
	public float yRot;
	@org.spongepowered.asm.mixin.Shadow
	public float zRot;
	@org.spongepowered.asm.mixin.Shadow
	public float xScale;
	@org.spongepowered.asm.mixin.Shadow
	public float yScale;
	@org.spongepowered.asm.mixin.Shadow
	public float zScale;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private java.util.List<net.minecraft.client.model.geom.ModelPart.Cube> cubes;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private java.util.Map<String, net.minecraft.client.model.geom.ModelPart> children;

	@org.spongepowered.asm.mixin.Shadow
	public abstract void resetPose();

	@Override
	public void velo$get(float[] v) {
		v[0] = this.x;
		v[1] = this.y;
		v[2] = this.z;
		v[3] = this.xRot;
		v[4] = this.yRot;
		v[5] = this.zRot;
		v[6] = this.xScale;
		v[7] = this.yScale;
		v[8] = this.zScale;
	}

	@Override
	public void velo$set(float[] v) {
		this.x = v[0];
		this.y = v[1];
		this.z = v[2];
		this.xRot = v[3];
		this.yRot = v[4];
		this.zRot = v[5];
		this.xScale = v[6];
		this.yScale = v[7];
		this.zScale = v[8];
	}

	@Override
	public void velo$rest() {
		this.resetPose();
	}

	@Override
	public java.util.Map<String, ?> velo$inside() {
		return this.children;
	}

	@Override
	public float[] velo$boxes() {
		float[] out = new float[this.cubes.size() * 6];
		int i = 0;
		for (var c : this.cubes) {
			out[i++] = c.minX;
			out[i++] = c.minY;
			out[i++] = c.minZ;
			out[i++] = c.maxX;
			out[i++] = c.maxY;
			out[i++] = c.maxZ;
		}
		return out;
	}

	@Override
	public float[] velo$front() {
		float[] out = null;
		float most = 0;
		for (var c : this.cubes) {
			float size = (c.maxX - c.minX) * (c.maxY - c.minY);
			for (var q : c.polygons) {
				if (size > most && q.normal().z() < -0.9f) {
					most = size;
					out = new float[] {9, 9, -9, -9};
					for (var v : q.vertices()) {
						out[0] = Math.min(out[0], v.u());
						out[1] = Math.min(out[1], v.v());
						out[2] = Math.max(out[2], v.u());
						out[3] = Math.max(out[3], v.v());
					}
				}
			}
		}
		return out;
	}
}
*///?}
