package net.veloclient.velo.client.emotes;

/**
 * Elbows and knees for emotes (1.21.10 and later): the player model's arms and legs - and their sleeve / trouser layers - are
 * cut into an upper and a lower half the first time an emote with bends plays on that model. The halves use the same skin
 * pixels the whole limb did, so with the joint straight the limb looks exactly as before; bent, the two halves meet on the
 * bisecting plane of the fold (the joint ring moves with it), so there is no gap and nothing sticks through. Each joint is two
 * nested parts, x then z fold, matching the emote file's lower = Rx(bx) Rz(bz). Armour stays one piece.
 */
public final class BendyLimbs {

	private BendyLimbs() {
	}

	//? if >=1.21.10 && <26.1 {
	private static final String[] LAYERS = {"right_sleeve", "left_sleeve", "right_pants", "left_pants"};
	// texture origins of the limb and of its layer: right arm, left arm, right leg, left leg
	private static final int[][] UV = {{40, 16, 40, 32}, {32, 48, 48, 48}, {0, 16, 0, 32}, {16, 48, 0, 48}};
	// per limb model part: its joints - the limb's own and its layer's (null when the layer couldn't be cut)
	private static final java.util.Map<net.minecraft.client.model.ModelPart, Joint[]> JOINTS = new java.util.WeakHashMap<>();

	// A joint box: draws its own (moving) vertices itself, so neither Sodium nor the cube corner cache replace them with the
	// rest box they remember.
	static final class BendCube extends net.minecraft.client.model.ModelPart.Cuboid {
		BendCube(int u, int v, float x, float y, float z, float w, float h, float d, float grow,
				java.util.Set<net.minecraft.util.math.Direction> faces) {
			super(u, v, x, y, z, w, h, d, grow, grow, grow, false, 64f, 64f, faces);
		}

		@Override
		public void renderCuboid(net.minecraft.client.util.math.MatrixStack.Entry pose, net.minecraft.client.render.VertexConsumer buffer, int light, int overlay, int color) {
			org.joml.Matrix4f matrix = pose.getPositionMatrix();
			org.joml.Vector3f scratch = new org.joml.Vector3f();
			for (var polygon : this.sides) {
				org.joml.Vector3f n = pose.transformNormal(polygon.direction(), scratch);
				float nx = n.x();
				float ny = n.y();
				float nz = n.z();
				for (var vertex : polygon.vertices()) {
					org.joml.Vector3f p = matrix.transformPosition(vertex.worldX(), vertex.worldY(), vertex.worldZ(), scratch);
					buffer.vertex(p.x(), p.y(), p.z(), color, vertex.u(), vertex.v(), overlay, light, nx, ny, nz);
				}
			}
		}
	}

	// One cut limb. The halves meet on the bisecting plane of the fold every frame (the joint ring of the upper half turns by
	// half the fold, the lower half's ring back by half): no gap and nothing sticking through, like a real elbow or knee.
	private static final class Joint {
		net.minecraft.client.model.ModelPart hinge;
		net.minecraft.client.model.ModelPart fold;
		BendCube upper;
		BendCube lower;
		net.minecraft.client.model.ModelPart.Vertex[][] upperRest;
		net.minecraft.client.model.ModelPart.Vertex[][] lowerRest;
		float cx;
		float jy;
		float cz;
		boolean bent;

		void set(float bx, float bz) {
			hinge.pitch = bx;
			fold.roll = bz;
			boolean straight = Math.abs(bx) < 1e-4f && Math.abs(bz) < 1e-4f;
			if (straight && !bent) {
				return;
			}
			bent = !straight;
			if (straight) {   // back to the exact rest box
				restore(upper, upperRest);
				restore(lower, lowerRest);
				return;
			}
			org.joml.Quaternionf q = new org.joml.Quaternionf().rotationX(bx).rotateZ(bz);
			org.joml.Quaternionf half = new org.joml.Quaternionf().slerp(q, 0.5f);
			org.joml.Quaternionf back = new org.joml.Quaternionf(half).conjugate();
			org.joml.Vector3f v = new org.joml.Vector3f();
			deform(upper, upperRest, true, half, v);
			deform(lower, lowerRest, false, back, v);
		}

		private static void restore(BendCube cube, net.minecraft.client.model.ModelPart.Vertex[][] rest) {
			for (int i = 0; i < cube.sides.length; i++) {
				System.arraycopy(rest[i], 0, cube.sides[i].vertices(), 0, rest[i].length);
			}
		}

		private void deform(BendCube cube, net.minecraft.client.model.ModelPart.Vertex[][] rest, boolean isUpper, org.joml.Quaternionf turn, org.joml.Vector3f v) {
			for (int i = 0; i < cube.sides.length; i++) {
				var out = cube.sides[i].vertices();
				var in = rest[i];
				for (int k = 0; k < in.length; k++) {
					var o = in[k];
					boolean joint = isUpper ? o.y() > jy - 3f : o.y() < 3f;
					if (!joint) {
						out[k] = o;
						continue;
					}
					if (isUpper) {
						v.set(o.x() - cx, 0f, o.z() - cz).rotate(turn);
						out[k] = new net.minecraft.client.model.ModelPart.Vertex(cx + v.x, jy + v.y, cz + v.z, o.u(), o.v());
					} else {
						v.set(o.x(), 0f, o.z()).rotate(turn);
						out[k] = new net.minecraft.client.model.ModelPart.Vertex(v.x, v.y, v.z, o.u(), o.v());
					}
				}
			}
		}
	}

	private static net.minecraft.client.model.ModelPart[] limbs(net.minecraft.client.render.entity.model.BipedEntityModel<?> model) {
		return new net.minecraft.client.model.ModelPart[] {model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
	}

	// Puts every joint of this model back straight (each frame, before an emote may bend them).
	public static void reset(net.minecraft.client.render.entity.model.BipedEntityModel<?> model) {
		if (JOINTS.isEmpty()) {
			return;
		}
		for (net.minecraft.client.model.ModelPart limb : limbs(model)) {
			Joint[] j = JOINTS.get(limb);
			if (j != null) {
				for (Joint joint : j) {
					if (joint != null) {
						joint.set(0f, 0f);
					}
				}
			}
		}
	}

	// With bends in the pose: the limbs' upper halves take the bendy upper rotation (written into the pose's limb rows).
	public static boolean prepare(float[] pose) {
		if (pose.length < EmoteLibrary.POSE_FLOATS || pose[EmoteLibrary.POSE_FLOATS - 1] < 0.5f) {
			return false;
		}
		for (int k = 0; k < 4; k++) {
			int b = EmoteLibrary.FLOATS_PER_FRAME + k * 5;
			int o = (2 + k) * 6;
			pose[o + 3] = pose[b + 2];
			pose[o + 4] = pose[b + 3];
			pose[o + 5] = pose[b + 4];
		}
		return true;
	}

	// Folds the elbows and knees by the pose's bends, at weight w.
	public static void apply(net.minecraft.client.render.entity.model.BipedEntityModel<?> model, float[] pose, float w) {
		net.minecraft.client.model.ModelPart[] limbs = limbs(model);
		for (int k = 0; k < 4; k++) {
			Joint[] j = JOINTS.computeIfAbsent(limbs[k], BendyLimbs::split);
			if (j == null) {
				continue;
			}
			int b = EmoteLibrary.FLOATS_PER_FRAME + k * 5;
			for (Joint joint : j) {
				if (joint != null) {
					joint.set(pose[b] * w, pose[b + 1] * w);
				}
			}
		}
	}

	private static Joint[] split(net.minecraft.client.model.ModelPart limb) {
		try {
			int k = -1;
			for (int i = 0; i < 4; i++) {
				if (limb.hasChild(LAYERS[i])) {
					k = i;
				}
			}
			if (k < 0) {
				return null;   // not a player limb
			}
			var acc = (net.veloclient.velo.client.mixin.ModelPartSplitAccessor) (Object) limb;
			var cubes = acc.velo$cubes();
			if (cubes.size() != 1 || Math.abs(cubes.get(0).maxY - cubes.get(0).minY - 12f) > 0.01f) {
				return null;
			}
			var box = cubes.get(0);
			net.minecraft.client.model.ModelPart layer = limb.getChild(LAYERS[k]);
			var lacc = (net.veloclient.velo.client.mixin.ModelPartSplitAccessor) (Object) layer;
			if (lacc.velo$cubes().size() != 1) {
				// the worn armour's models are player models too, with empty sleeve/pants parts: cutting their box would
				// swap it for a skin-sized, skin-mapped one for the rest of the session (BUG-246)
				return null;
			}
			Joint own = cut(limb, box, UV[k][0], UV[k][1], 0f);
			Joint skin = cut(layer, box, UV[k][2], UV[k][3], 0.25f);
			return new Joint[] {own, skin};
		} catch (RuntimeException | LinkageError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Bendy limbs: couldn't split a limb", e);
			return null;
		}
	}

	// Cuts one 12 px box of `part` into an upper half (kept on the part) and a lower half on two nested joint parts; the hinge
	// sits on the limb's centre line (`shape` is the limb's own box, so a layer folds around the same line).
	private static Joint cut(net.minecraft.client.model.ModelPart part, net.minecraft.client.model.ModelPart.Cuboid shape, int u, int v, float grow) {
		float x = shape.minX;
		float y = shape.minY;
		float z = shape.minZ;
		float w = shape.maxX - shape.minX;
		float d = shape.maxZ - shape.minZ;
		float cx = x + w / 2f;
		float cz = z + d / 2f;
		float jy = y + 6f;
		var up = net.minecraft.util.math.Direction.UP;
		java.util.Set<net.minecraft.util.math.Direction> sides = java.util.EnumSet.of(net.minecraft.util.math.Direction.NORTH, net.minecraft.util.math.Direction.SOUTH, net.minecraft.util.math.Direction.EAST, net.minecraft.util.math.Direction.WEST);
		BendCube upper = new BendCube(u, v, x, y, z, w, 6f, d, grow, java.util.EnumSet.complementOf(java.util.EnumSet.of(up)));
		BendCube lower = new BendCube(u, v + 6, x - cx, 0f, z - cz, w, 6f, d, grow, sides);
		net.minecraft.client.model.ModelPart.Cuboid cap = new net.minecraft.client.model.ModelPart.Cuboid(u, v, x - cx, 6f, z - cz, w, 0f, d, grow, grow, grow, false, 64f, 64f, java.util.EnumSet.of(up));
		var acc = (net.veloclient.velo.client.mixin.ModelPartSplitAccessor) (Object) part;
		net.minecraft.client.model.ModelPart fold = new net.minecraft.client.model.ModelPart(java.util.List.of(lower, cap), new java.util.HashMap<>());
		net.minecraft.client.model.ModelPart hinge = new net.minecraft.client.model.ModelPart(java.util.List.of(), new java.util.HashMap<>(java.util.Map.of("velo_fold", fold)));
		hinge.setDefaultTransform(net.minecraft.client.model.ModelTransform.origin(cx, jy, cz));
		hinge.resetTransform();
		java.util.Map<String, net.minecraft.client.model.ModelPart> children = new java.util.HashMap<>(acc.velo$children());
		children.put("velo_hinge", hinge);
		acc.velo$setChildren(children);
		acc.velo$setCubes(java.util.List.of(upper));
		Joint j = new Joint();
		j.hinge = hinge;
		j.fold = fold;
		j.upper = upper;
		j.lower = lower;
		j.upperRest = rest(upper);
		j.lowerRest = rest(lower);
		j.cx = cx;
		j.jy = jy;
		j.cz = cz;
		return j;
	}

	private static net.minecraft.client.model.ModelPart.Vertex[][] rest(BendCube cube) {
		var out = new net.minecraft.client.model.ModelPart.Vertex[cube.sides.length][];
		for (int i = 0; i < out.length; i++) {
			out[i] = cube.sides[i].vertices().clone();
		}
		return out;
	}
	//?} else if >=26.1 {
	/*private static final String[] LAYERS = {"right_sleeve", "left_sleeve", "right_pants", "left_pants"};
	// texture origins of the limb and of its layer: right arm, left arm, right leg, left leg
	private static final int[][] UV = {{40, 16, 40, 32}, {32, 48, 48, 48}, {0, 16, 0, 32}, {16, 48, 0, 48}};
	// per limb model part: its joints - the limb's own and its layer's (null when the layer couldn't be cut)
	private static final java.util.Map<net.minecraft.client.model.geom.ModelPart, Joint[]> JOINTS = new java.util.WeakHashMap<>();

	// A joint box: draws its own (moving) vertices itself, so neither Sodium nor the cube corner cache replace them with the
	// rest box they remember.
	static final class BendCube extends net.minecraft.client.model.geom.ModelPart.Cube {
		BendCube(int u, int v, float x, float y, float z, float w, float h, float d, float grow,
				java.util.Set<net.minecraft.core.Direction> faces) {
			super(u, v, x, y, z, w, h, d, grow, grow, grow, false, 64f, 64f, faces);
		}

		@Override
		public void compile(com.mojang.blaze3d.vertex.PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer buffer, int light, int overlay, int color) {
			org.joml.Matrix4f matrix = pose.pose();
			org.joml.Vector3f scratch = new org.joml.Vector3f();
			for (var polygon : this.polygons) {
				org.joml.Vector3f n = pose.transformNormal(polygon.normal(), scratch);
				float nx = n.x();
				float ny = n.y();
				float nz = n.z();
				for (var vertex : polygon.vertices()) {
					org.joml.Vector3f p = matrix.transformPosition(vertex.worldX(), vertex.worldY(), vertex.worldZ(), scratch);
					buffer.addVertex(p.x(), p.y(), p.z(), color, vertex.u(), vertex.v(), overlay, light, nx, ny, nz);
				}
			}
		}
	}

	// One cut limb. The halves meet on the bisecting plane of the fold every frame (the joint ring of the upper half turns by
	// half the fold, the lower half's ring back by half): no gap and nothing sticking through, like a real elbow or knee.
	private static final class Joint {
		net.minecraft.client.model.geom.ModelPart hinge;
		net.minecraft.client.model.geom.ModelPart fold;
		BendCube upper;
		BendCube lower;
		net.minecraft.client.model.geom.ModelPart.Vertex[][] upperRest;
		net.minecraft.client.model.geom.ModelPart.Vertex[][] lowerRest;
		float cx;
		float jy;
		float cz;
		boolean bent;

		void set(float bx, float bz) {
			hinge.xRot = bx;
			fold.zRot = bz;
			boolean straight = Math.abs(bx) < 1e-4f && Math.abs(bz) < 1e-4f;
			if (straight && !bent) {
				return;
			}
			bent = !straight;
			if (straight) {   // back to the exact rest box
				restore(upper, upperRest);
				restore(lower, lowerRest);
				return;
			}
			org.joml.Quaternionf q = new org.joml.Quaternionf().rotationX(bx).rotateZ(bz);
			org.joml.Quaternionf half = new org.joml.Quaternionf().slerp(q, 0.5f);
			org.joml.Quaternionf back = new org.joml.Quaternionf(half).conjugate();
			org.joml.Vector3f v = new org.joml.Vector3f();
			deform(upper, upperRest, true, half, v);
			deform(lower, lowerRest, false, back, v);
		}

		private static void restore(BendCube cube, net.minecraft.client.model.geom.ModelPart.Vertex[][] rest) {
			for (int i = 0; i < cube.polygons.length; i++) {
				System.arraycopy(rest[i], 0, cube.polygons[i].vertices(), 0, rest[i].length);
			}
		}

		private void deform(BendCube cube, net.minecraft.client.model.geom.ModelPart.Vertex[][] rest, boolean isUpper, org.joml.Quaternionf turn, org.joml.Vector3f v) {
			for (int i = 0; i < cube.polygons.length; i++) {
				var out = cube.polygons[i].vertices();
				var in = rest[i];
				for (int k = 0; k < in.length; k++) {
					var o = in[k];
					boolean joint = isUpper ? o.y() > jy - 3f : o.y() < 3f;
					if (!joint) {
						out[k] = o;
						continue;
					}
					if (isUpper) {
						v.set(o.x() - cx, 0f, o.z() - cz).rotate(turn);
						out[k] = new net.minecraft.client.model.geom.ModelPart.Vertex(cx + v.x, jy + v.y, cz + v.z, o.u(), o.v());
					} else {
						v.set(o.x(), 0f, o.z()).rotate(turn);
						out[k] = new net.minecraft.client.model.geom.ModelPart.Vertex(v.x, v.y, v.z, o.u(), o.v());
					}
				}
			}
		}
	}

	private static net.minecraft.client.model.geom.ModelPart[] limbs(net.minecraft.client.model.HumanoidModel<?> model) {
		return new net.minecraft.client.model.geom.ModelPart[] {model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
	}

	// Puts every joint of this model back straight (each frame, before an emote may bend them).
	public static void reset(net.minecraft.client.model.HumanoidModel<?> model) {
		if (JOINTS.isEmpty()) {
			return;
		}
		for (net.minecraft.client.model.geom.ModelPart limb : limbs(model)) {
			Joint[] j = JOINTS.get(limb);
			if (j != null) {
				for (Joint joint : j) {
					if (joint != null) {
						joint.set(0f, 0f);
					}
				}
			}
		}
	}

	// With bends in the pose: the limbs' upper halves take the bendy upper rotation (written into the pose's limb rows).
	public static boolean prepare(float[] pose) {
		if (pose.length < EmoteLibrary.POSE_FLOATS || pose[EmoteLibrary.POSE_FLOATS - 1] < 0.5f) {
			return false;
		}
		for (int k = 0; k < 4; k++) {
			int b = EmoteLibrary.FLOATS_PER_FRAME + k * 5;
			int o = (2 + k) * 6;
			pose[o + 3] = pose[b + 2];
			pose[o + 4] = pose[b + 3];
			pose[o + 5] = pose[b + 4];
		}
		return true;
	}

	// Folds the elbows and knees by the pose's bends, at weight w.
	public static void apply(net.minecraft.client.model.HumanoidModel<?> model, float[] pose, float w) {
		net.minecraft.client.model.geom.ModelPart[] limbs = limbs(model);
		for (int k = 0; k < 4; k++) {
			Joint[] j = JOINTS.computeIfAbsent(limbs[k], BendyLimbs::split);
			if (j == null) {
				continue;
			}
			int b = EmoteLibrary.FLOATS_PER_FRAME + k * 5;
			for (Joint joint : j) {
				if (joint != null) {
					joint.set(pose[b] * w, pose[b + 1] * w);
				}
			}
		}
	}

	private static Joint[] split(net.minecraft.client.model.geom.ModelPart limb) {
		try {
			int k = -1;
			for (int i = 0; i < 4; i++) {
				if (limb.hasChild(LAYERS[i])) {
					k = i;
				}
			}
			if (k < 0) {
				return null;   // not a player limb
			}
			var acc = (net.veloclient.velo.client.mixin.ModelPartSplitAccessor) (Object) limb;
			var cubes = acc.velo$cubes();
			if (cubes.size() != 1 || Math.abs(cubes.get(0).maxY - cubes.get(0).minY - 12f) > 0.01f) {
				return null;
			}
			var box = cubes.get(0);
			net.minecraft.client.model.geom.ModelPart layer = limb.getChild(LAYERS[k]);
			var lacc = (net.veloclient.velo.client.mixin.ModelPartSplitAccessor) (Object) layer;
			if (lacc.velo$cubes().size() != 1) {
				// the worn armour's models are player models too, with empty sleeve/pants parts: cutting their box would
				// swap it for a skin-sized, skin-mapped one for the rest of the session (BUG-246)
				return null;
			}
			Joint own = cut(limb, box, UV[k][0], UV[k][1], 0f);
			Joint skin = cut(layer, box, UV[k][2], UV[k][3], 0.25f);
			return new Joint[] {own, skin};
		} catch (RuntimeException | LinkageError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Bendy limbs: couldn't split a limb", e);
			return null;
		}
	}

	// Cuts one 12 px box of `part` into an upper half (kept on the part) and a lower half on two nested joint parts; the hinge
	// sits on the limb's centre line (`shape` is the limb's own box, so a layer folds around the same line).
	private static Joint cut(net.minecraft.client.model.geom.ModelPart part, net.minecraft.client.model.geom.ModelPart.Cube shape, int u, int v, float grow) {
		float x = shape.minX;
		float y = shape.minY;
		float z = shape.minZ;
		float w = shape.maxX - shape.minX;
		float d = shape.maxZ - shape.minZ;
		float cx = x + w / 2f;
		float cz = z + d / 2f;
		float jy = y + 6f;
		var up = net.minecraft.core.Direction.UP;
		java.util.Set<net.minecraft.core.Direction> sides = java.util.EnumSet.of(net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST);
		BendCube upper = new BendCube(u, v, x, y, z, w, 6f, d, grow, java.util.EnumSet.complementOf(java.util.EnumSet.of(up)));
		BendCube lower = new BendCube(u, v + 6, x - cx, 0f, z - cz, w, 6f, d, grow, sides);
		net.minecraft.client.model.geom.ModelPart.Cube cap = new net.minecraft.client.model.geom.ModelPart.Cube(u, v, x - cx, 6f, z - cz, w, 0f, d, grow, grow, grow, false, 64f, 64f, java.util.EnumSet.of(up));
		var acc = (net.veloclient.velo.client.mixin.ModelPartSplitAccessor) (Object) part;
		net.minecraft.client.model.geom.ModelPart fold = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(lower, cap), new java.util.HashMap<>());
		net.minecraft.client.model.geom.ModelPart hinge = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), new java.util.HashMap<>(java.util.Map.of("velo_fold", fold)));
		hinge.setInitialPose(net.minecraft.client.model.geom.PartPose.offset(cx, jy, cz));
		hinge.resetPose();
		java.util.Map<String, net.minecraft.client.model.geom.ModelPart> children = new java.util.HashMap<>(acc.velo$children());
		children.put("velo_hinge", hinge);
		acc.velo$setChildren(children);
		acc.velo$setCubes(java.util.List.of(upper));
		Joint j = new Joint();
		j.hinge = hinge;
		j.fold = fold;
		j.upper = upper;
		j.lower = lower;
		j.upperRest = rest(upper);
		j.lowerRest = rest(lower);
		j.cx = cx;
		j.jy = jy;
		j.cz = cz;
		return j;
	}

	private static net.minecraft.client.model.geom.ModelPart.Vertex[][] rest(BendCube cube) {
		var out = new net.minecraft.client.model.geom.ModelPart.Vertex[cube.polygons.length][];
		for (int i = 0; i < out.length; i++) {
			out[i] = cube.polygons[i].vertices().clone();
		}
		return out;
	}
	*///?}
}
