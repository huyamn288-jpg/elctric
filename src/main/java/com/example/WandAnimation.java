package com.example;

import java.util.ArrayList;
import java.util.List;

import com.mojang.math.Transformation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;

// Timeline (ticks, 20 per second):
//   0 .. 30    : cracks spread on the ground
//   30         : a hole is dug in the shape of the model
//   30 .. 59   : the wand rises out of the hole (1.46 s)
//   59 .. 78   : the four hands open outward (0.96 s)
//   78 .. 678  : electricity in all directions for 30 s, digging as it hits
//   678        : explosion: smoke, ~50 blocks thrown, the model disappears
public final class WandAnimation {

	private static final int PRE_TICKS = 30;
	private static final int RISE_TICKS = 29;
	private static final int OPEN_TICKS = 19;
	private static final int ELEC_START = PRE_TICKS + RISE_TICKS + OPEN_TICKS; // 78
	private static final int ELEC_TICKS = 600;                                 // 30 seconds
	private static final int BOOM_TICK = ELEC_START + ELEC_TICKS;             // 678
	private static final int END_TICK = BOOM_TICK + 40;

	private static final double RISE = 6.688;
	private static final double CYL_HEIGHT = 6.625;
	private static final double CYL_CENTER_Y = -3.5625;
	private static final double CUBE_CENTER_Y = -0.875;
	private static final double HAND_LENGTH = 4.375;
	private static final double HAND_THICK = 0.25;
	private static final double HAND_H = 0.5;
	private static final double HAND_REACH = 0.9;

	private static final double HOLE_RADIUS = 1.4;
	private static final int HOLE_DEPTH = 7;

	private static final int ARCS = 12;
	private static final double ARC_RANGE = 14.0;
	private static final double ARC_SPEED = 0.6;     // blocks per tick
	private static final int DEBRIS_COUNT = 50;
	private static final double BOOM_RADIUS = 4.0;

	private static class Anim {
		final ServerLevel level;
		final Vec3 origin;
		final RandomSource random;
		final Display.ItemDisplay cyl;
		final Display.ItemDisplay cube;
		final List<Display.ItemDisplay> hands = new ArrayList<>();
		int age = 0;

		Anim(ServerLevel level, Vec3 origin) {
			this.level = level;
			this.origin = origin;
			this.random = level.getRandom();
			this.cyl = makePart(level, ExampleMod.WAND_CYL);
			this.cube = makePart(level, ExampleMod.WAND_CUBE);
			for (int i = 0; i < 4; i++) {
				hands.add(makePart(level, ExampleMod.WAND_HAND));
			}
		}
	}

	private static final List<Anim> ACTIVE = new ArrayList<>();

	private WandAnimation() {}

	public static void start(ServerLevel level, Vec3 origin) {
		ACTIVE.add(new Anim(level, origin));
		level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 2.0f, 0.8f);
	}

	private static Display.ItemDisplay makePart(ServerLevel level, Item item) {
		Display.ItemDisplay d = new Display.ItemDisplay(displayType("item_display"), level);
		d.setItemStack(new ItemStack(item));
		d.setBillboardConstraints(Display.BillboardConstraints.FIXED);
		return d;
	}

	@SuppressWarnings("unchecked")
	private static <T extends Display> EntityType<T> displayType(String name) {
		return (EntityType<T>) BuiltInRegistries.ENTITY_TYPE.getValue(
				Identifier.fromNamespaceAndPath("minecraft", name));
	}

	public static void tick(MinecraftServer server) {
		for (int i = ACTIVE.size() - 1; i >= 0; i--) {
			Anim a = ACTIVE.get(i);
			a.age++;

			if (a.age < PRE_TICKS) {
				cracks(a);
			} else if (a.age == PRE_TICKS) {
				digHole(a);
				spawnParts(a);
			} else if (a.age < BOOM_TICK) {
				update(a);
				if (a.age >= ELEC_START) electricity(a);
			} else if (a.age == BOOM_TICK) {
				explode(a);
			} else if (a.age >= END_TICK) {
				ACTIVE.remove(i);
			}
		}
	}

	private static void spawnParts(Anim a) {
		a.level.addFreshEntity(a.cyl);
		a.level.addFreshEntity(a.cube);
		for (Display.ItemDisplay h : a.hands) a.level.addFreshEntity(h);
	}

	// Phase 1: cracks spread out from the center
	private static void cracks(Anim a) {
		double progress = a.age / (double) PRE_TICKS;
		double maxLen = 3.0 * progress;
		for (int line = 0; line < 8; line++) {
			double ang = line * Math.PI / 4.0 + 0.2;
			for (double d = 1.0; d <= maxLen; d += 0.4) {
				double x = a.origin.x + Math.cos(ang) * d;
				double z = a.origin.z + Math.sin(ang) * d;
				BlockPos under = BlockPos.containing(x, a.origin.y - 0.5, z);
				BlockState s = a.level.getBlockState(under);
				if (!s.isAir()) {
					a.level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s),
							x, a.origin.y + 0.05, z, 1, 0.05, 0.02, 0.05, 0.02);
				}
			}
		}
		if (a.age % 6 == 0) {
			a.level.sendParticles(ParticleTypes.LARGE_SMOKE, a.origin.x, a.origin.y + 0.2, a.origin.z,
					4, 1.5, 0.1, 1.5, 0.01);
		}
	}

	// Digs a hole shaped like the cylinder under the spot
	private static void digHole(Anim a) {
		BlockPos center = BlockPos.containing(a.origin.x, a.origin.y, a.origin.z);
		int r = (int) Math.ceil(HOLE_RADIUS);
		for (int dx = -r; dx <= r; dx++) {
			for (int dz = -r; dz <= r; dz++) {
				if (dx * dx + dz * dz > HOLE_RADIUS * HOLE_RADIUS) continue;
				for (int dy = -HOLE_DEPTH; dy <= 0; dy++) {
					BlockPos p = center.offset(dx, dy, dz);
					BlockState s = a.level.getBlockState(p);
					if (s.isAir() || s.getDestroySpeed(a.level, p) < 0) continue;
					a.level.removeBlock(p, false);
				}
			}
		}
		a.level.playSound(null, a.origin.x, a.origin.y, a.origin.z,
				SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 2.0f, 0.6f);
	}

	// Rise and open the hands (this is the same movement as before, shifted by the pre-phase)
	private static void update(Anim a) {
		int rel = a.age - PRE_TICKS;
		double rise = RISE * ease(Math.min(rel, RISE_TICKS) / (double) RISE_TICKS);
		double open = ease(clamp((rel - RISE_TICKS) / (double) OPEN_TICKS));
		Vec3 o = a.origin;

		place(a.cyl, o.x, o.y + CYL_CENTER_Y + rise, o.z, 1.0, CYL_HEIGHT, 1.0, new Quaternionf());
		place(a.cube, o.x, o.y + CUBE_CENTER_Y + rise, o.z, 1.0, HAND_H, 1.0, new Quaternionf());

		double topY = o.y + (CYL_CENTER_Y + CYL_HEIGHT / 2.0) + rise;

		for (int i = 0; i < 4; i++) {
			double ang = i * Math.PI / 2.0;
			double dx = Math.cos(ang);
			double dz = Math.sin(ang);

			double hx = lerp(o.x + dx * HAND_REACH, o.x + dx * HAND_THICK, open);
			double hz = lerp(o.z + dz * HAND_REACH, o.z + dz * HAND_THICK, open);
			double hy = topY + lerp(0.0, HAND_LENGTH / 2.0, open);

			Quaternionf dirRot = new Quaternionf().rotationY((float) -ang);
			Quaternionf tilt = new Quaternionf().rotationAxis(
					(float) (open * Math.PI / 2.0), (float) (-Math.sin(ang)), 0f, (float) Math.cos(ang));
			Quaternionf rot = new Quaternionf(tilt).mul(dirRot);

			place(a.hands.get(i), hx, hy, hz, HAND_LENGTH, HAND_H, HAND_THICK, rot);
		}
	}

	// Phase 3: 2D electricity spreads over the ground in all directions and digs where it touches
	private static void electricity(Anim a) {
		int elapsed = a.age - ELEC_START;
		RandomSource r = a.random;
		DustParticleOptions blue = new DustParticleOptions(0x66CCFF, 1.2f);

		for (int i = 0; i < ARCS; i++) {
			double base = i * Math.PI * 2.0 / ARCS;
			double ang = base + Math.sin(elapsed * 0.1 + i) * 0.12;

			double head = Math.min(ARC_RANGE, elapsed * ARC_SPEED);
			double prev = Math.min(ARC_RANGE, Math.max(0, elapsed - 1) * ARC_SPEED);

			// Zigzag segment from the previous head to the new head
			for (double d = prev; d <= head; d += 0.3) {
				jaggedSpark(a, ang, d, r, blue);
			}

			// Dig where the arc head touches the ground
			double hx = a.origin.x + Math.cos(ang) * head;
			double hz = a.origin.z + Math.sin(ang) * head;
			digAt(a, hx, hz);
			a.level.sendParticles(ParticleTypes.ELECTRIC_SPARK, hx, a.origin.y + 0.1, hz, 3, 0.2, 0.05, 0.2, 0.05);
		}

		// Random crackle along the arcs once they reached full range
		for (int k = 0; k < 4; k++) {
			int i = r.nextInt(ARCS);
			double ang = i * Math.PI * 2.0 / ARCS;
			double d = r.nextDouble() * ARC_RANGE;
			jaggedSpark(a, ang, d, r, blue);
		}

		if (elapsed % 20 == 0) {
			a.level.playSound(null, a.origin.x, a.origin.y, a.origin.z,
					SoundEvents.STONE_STEP, SoundSource.BLOCKS, 1.5f, 0.5f);
		}
	}

	// One small zigzag piece of a lightning arc, drawn flat on the ground
	private static void jaggedSpark(Anim a, double ang, double d, RandomSource r, DustParticleOptions blue) {
		double px = -Math.sin(ang);
		double pz = Math.cos(ang);
		double jitter = (r.nextDouble() - 0.5) * 0.6;
		double x = a.origin.x + Math.cos(ang) * d + px * jitter;
		double z = a.origin.z + Math.sin(ang) * d + pz * jitter;
		a.level.sendParticles(blue, x, a.origin.y + 0.15, z, 1, 0, 0, 0, 0);
		if (r.nextInt(3) == 0) {
			a.level.sendParticles(ParticleTypes.END_ROD, x, a.origin.y + 0.2, z, 1, 0, 0, 0, 0);
		}
	}

	// Digs a small hole at a point on the ground
	private static void digAt(Anim a, double x, double z) {
		BlockPos ground = BlockPos.containing(x, a.origin.y, z);
		for (int dy = 0; dy >= -1; dy--) {
			BlockPos p = ground.offset(0, dy, 0);
			BlockState s = a.level.getBlockState(p);
			if (!s.isAir() && s.getDestroySpeed(a.level, p) >= 0) {
				a.level.removeBlock(p, false);
			}
		}
	}

	// Phase 4: the model explodes, smoke rises, about 50 blocks fly out, the model is gone
	private static void explode(Anim a) {
		Vec3 o = a.origin;
		BlockPos center = BlockPos.containing(o.x, o.y, o.z);
		RandomSource r = a.random;

		a.cyl.discard();
		a.cube.discard();
		for (Display.ItemDisplay h : a.hands) h.discard();

		int thrown = 0;
		int rr = (int) Math.ceil(BOOM_RADIUS);
		for (int dx = -rr; dx <= rr && thrown < DEBRIS_COUNT; dx++) {
			for (int dy = -1; dy <= rr && thrown < DEBRIS_COUNT; dy++) {
				for (int dz = -rr; dz <= rr && thrown < DEBRIS_COUNT; dz++) {
					if (dx * dx + dy * dy + dz * dz > BOOM_RADIUS * BOOM_RADIUS) continue;
					BlockPos p = center.offset(dx, dy, dz);
					BlockState s = a.level.getBlockState(p);
					if (s.isAir() || s.getDestroySpeed(a.level, p) < 0) continue;

					a.level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s),
							p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 1, 0, 0, 0, 1.2);
					a.level.removeBlock(p, false);
					thrown++;
				}
			}
		}

		a.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, o.x, o.y + 1, o.z, 2, 1.5, 1.0, 1.5, 0.0);
		a.level.sendParticles(ParticleTypes.LARGE_SMOKE, o.x, o.y + 2, o.z, 200, 4.0, 2.0, 4.0, 0.08);
		a.level.sendParticles(ParticleTypes.FLAME, o.x, o.y + 1, o.z, 120, 3.0, 1.0, 3.0, 0.15);
		a.level.playSound(null, o.x, o.y, o.z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 6.0f, 0.7f);
	}

	private static void place(Display.ItemDisplay d, double x, double y, double z,
							  double sx, double sy, double sz, Quaternionf rot) {
		d.setPos(x, y, z);
		d.setTransformation(new Transformation(
				new Vector3f(0, 0, 0),
				rot,
				new Vector3f((float) sx, (float) sy, (float) sz),
				new Quaternionf()));
	}

	private static double ease(double t) {
		t = clamp(t);
		return t * t * (3 - 2 * t);
	}

	private static double clamp(double t) {
		return Math.max(0.0, Math.min(1.0, t));
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}
}
