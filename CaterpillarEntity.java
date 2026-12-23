package com.example.caterpillarmod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class CaterpillarEntity extends Monster implements GeoEntity {
    /** El orden coincide con el de caterpillar_hitbox.bin */
    enum Anim {
        IDLE("idle", 120, true, false),
        TUMBLE_WALK_INPLACE("tumble_walk_inplace", 60, true, false),
        ATTACK_SCREAM("attack_scream", 88, false, false),
        ATTACK_SCREAM_2("attack_scream_2", 84, false, false),
        CROUCH("crouch", 68, false, true),
        CRAWL("crawl", 128, true, false),
        FLIP_INPLACE("flip_inplace", 32, true, false),
        RUN_INPLACE("run_inplace", 33, true, false),
        COIL("coil", 168, false, true),
        COIL_CANCEL("coil_cancel", 64, false, false);

        final int ticks;
        final RawAnimation raw;

        Anim(String name, int ticks, boolean loop, boolean hold) {
            this.ticks = ticks;
            this.raw = loop ? RawAnimation.begin().thenLoop(name)
                    : hold ? RawAnimation.begin().thenPlayAndHold(name)
                    : RawAnimation.begin().thenPlay(name);
        }

        boolean loops() {
            return this == IDLE || this == TUMBLE_WALK_INPLACE || this == CRAWL
                    || this == FLIP_INPLACE || this == RUN_INPLACE;
        }
    }

    // Ajustes faciles de cambiar
    private static final double SCREAM_DISTANCE = 8.0D;
    private static final double RUN_DISTANCE = 16.0D;   // si te alejas mas, corre
    private static final double COIL_DISTANCE = 3.0D;
    private static final double FLIP_BLOCKS = 7.0D;     // bloques por vuelta
    private static final float FAST = 1.5F;             // velocidad del flip rapido

    /** animacion | (rapido << 8) | (numero de cambio << 9) */
    private static final EntityDataAccessor<Integer> STATE =
            SynchedEntityData.defineId(CaterpillarEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final CaterpillarPart[] parts = new CaterpillarPart[HitboxData.CUBES];
    private int animStart;
    private int shownState = -1;

    public CaterpillarEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 20;
        this.setMaxUpStep(1.0F);
        for (int i = 0; i < parts.length; i++) parts[i] = new CaterpillarPart(this);
        // Reserva ids para las partes, para que no choquen con otras entidades
        try {
            AtomicInteger counter = (AtomicInteger) ObfuscationReflectionHelper
                    .findField(Entity.class, "f_19843_").get(null);
            setId(counter.getAndAdd(parts.length + 1) + 1);
        } catch (Exception e) {
            setId(getId());
        }
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 100.0D)
                .add(Attributes.ATTACK_DAMAGE, 15.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.23D)
                .add(Attributes.FOLLOW_RANGE, 40.0D);
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        if (parts != null)
            for (int i = 0; i < parts.length; i++) parts[i].setId(id + i + 1);
    }

    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public PartEntity<?>[] getParts() {
        return parts;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STATE, 0);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STATE.equals(key)) animStart = tickCount;
    }

    Anim anim() {
        return Anim.values()[entityData.get(STATE) & 0xFF];
    }

    boolean fast() {
        return (entityData.get(STATE) & 0x100) != 0;
    }

    private void play(Anim next, boolean fast) {
        if (anim() == next && fast() == fast) return;
        int serial = (entityData.get(STATE) >>> 9) + 1;
        entityData.set(STATE, next.ordinal() | (fast ? 0x100 : 0) | (serial << 9));
        animStart = tickCount;
    }

    private int animTicks() {
        return (int) ((tickCount - animStart) * (fast() ? FAST : 1.0F));
    }

    @Override
    public void aiStep() {
        super.aiStep();
        updateParts();
    }

    private void updateParts() {
        Anim anim = anim();
        float[][][] frames = HitboxData.FRAMES[anim.ordinal()];
        int t = animTicks();
        float[][] frame = frames[anim.loops() ? t % anim.ticks : Math.min(t, frames.length - 1)];
        double yaw = Math.toRadians(yBodyRot);
        double cos = Math.cos(yaw), sin = Math.sin(yaw);

        for (int i = 0; i < parts.length; i++) {
            float[] b = frame[i];
            double x = getX() + b[0] * cos - b[2] * sin;
            double y = getY() + b[1];
            double z = getZ() + b[0] * sin + b[2] * cos;
            double ex = 0, ey = 0, ez = 0;
            for (int a = 3; a < 12; a += 3) {
                ex += Math.abs(b[a] * cos - b[a + 2] * sin);
                ey += Math.abs(b[a + 1]);
                ez += Math.abs(b[a] * sin + b[a + 2] * cos);
            }
            parts[i].setPos(x, y - ey, z);
            parts[i].setBoundingBox(new AABB(x - ex, y - ey, z - ez, x + ex, y + ey, z + ez));
        }
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(8.0D, 8.0D, 8.0D);
    }

    /** Vanilla no prende mobs con mechero: se agrega para poder cortar el enrollado. */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE)) {
            if (!level().isClientSide) {
                setSecondsOnFire(5);
                playSound(SoundEvents.FLINTANDSTEEL_USE, 1.0F, 1.0F);
                if (stack.is(Items.FIRE_CHARGE)) {
                    if (!player.getAbilities().instabuild) stack.shrink(1);
                } else {
                    stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
                }
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.mobInteract(player, hand);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new HuntGoal());
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 1.0D) {
            @Override
            public void start() {
                super.start();
                play(Anim.TUMBLE_WALK_INPLACE, false);
            }

            @Override
            public void stop() {
                super.stop();
                play(Anim.IDLE, false);
            }
        });
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    private enum Mode { CHASE, SCREAM, RUN, CROUCH, COIL, CANCEL }

    /** Persecucion completa: grito, flip, carrera, tunel y enrollado. */
    private class HuntGoal extends Goal {
        private Mode mode = Mode.CHASE;
        private int ticks;
        private int coilReadyAt;
        private boolean screamed;
        private boolean fastFlip;
        private boolean crawling;
        private Vec3 held;

        HuntGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            switchTo(Mode.CHASE);
            screamed = fastFlip = crawling = false;
            setAggressive(true);
        }

        @Override
        public void stop() {
            held = null;
            setAggressive(false);
            getNavigation().stop();
            play(Anim.IDLE, false);
        }

        private void switchTo(Mode next) {
            mode = next;
            ticks = 0;
        }

        @Override
        public void tick() {
            LivingEntity target = getTarget();
            if (target == null) return;
            ticks++;
            switch (mode) {
                case SCREAM -> {
                    face(target);
                    if (ticks >= anim().ticks) switchTo(Mode.CHASE);
                }
                case CROUCH -> {
                    if (ticks >= Anim.CROUCH.ticks) {
                        crawling = true;
                        switchTo(Mode.CHASE);
                    }
                }
                case COIL -> coil(target);
                case CANCEL -> {
                    if (ticks >= Anim.COIL_CANCEL.ticks) switchTo(Mode.CHASE);
                }
                case RUN -> {
                    move(target, speedFor(FAST));
                    if (ticks >= Anim.RUN_INPLACE.ticks) {
                        fastFlip = true;
                        switchTo(Mode.CHASE);
                    }
                }
                case CHASE -> chase(target);
            }
        }

        private void chase(LivingEntity target) {
            double dist = distanceTo(target);
            boolean tunnel = lowCeiling(blockPosition()) || lowCeiling(nextPos());

            if (tunnel) {
                if (!crawling) {
                    getNavigation().stop();
                    play(Anim.CROUCH, false);
                    switchTo(Mode.CROUCH);
                    return;
                }
            } else {
                crawling = false;
            }

            if (dist <= COIL_DISTANCE && tickCount >= coilReadyAt && !isOnFire() && hasLineOfSight(target)) {
                startCoil(target);
                return;
            }
            if (crawling) {
                play(Anim.CRAWL, false);
                move(target, 1.0D);
                return;
            }
            if (!screamed && dist <= SCREAM_DISTANCE && hasLineOfSight(target)) {
                screamed = true;
                getNavigation().stop();
                play(random.nextBoolean() ? Anim.ATTACK_SCREAM : Anim.ATTACK_SCREAM_2, false);
                switchTo(Mode.SCREAM);
                return;
            }
            if (dist > RUN_DISTANCE && screamed && !fastFlip) {
                play(Anim.RUN_INPLACE, false);
                switchTo(Mode.RUN);
                return;
            }
            if (screamed && dist <= SCREAM_DISTANCE) {
                fastFlip = false;
                play(Anim.TUMBLE_WALK_INPLACE, false);   // acecho amenazante
                move(target, 1.0D);
            } else {
                play(Anim.FLIP_INPLACE, fastFlip);
                move(target, speedFor(fastFlip ? FAST : 1.0F));
            }
        }

        /** Modificador de velocidad para avanzar FLIP_BLOCKS por cada vuelta. */
        private double speedFor(float rate) {
            double blocksPerTick = FLIP_BLOCKS * rate / Anim.FLIP_INPLACE.ticks;
            return Math.sqrt(blocksPerTick / 2.16D) / getAttributeValue(Attributes.MOVEMENT_SPEED);
        }

        private void move(LivingEntity target, double speed) {
            face(target);
            if (distanceTo(target) > 1.5D) getNavigation().moveTo(target, speed);
            else getNavigation().stop();
        }

        private void face(LivingEntity target) {
            getLookControl().setLookAt(target, 30.0F, 30.0F);
        }

        private BlockPos nextPos() {
            var path = getNavigation().getPath();
            return path == null || path.isDone() ? blockPosition() : path.getNextNodePos();
        }

        /** Hay un bloque solido justo encima: es un tunel. */
        private boolean lowCeiling(BlockPos pos) {
            BlockPos up = pos.above();
            return !level().getBlockState(up).getCollisionShape(level(), up).isEmpty();
        }

        private void startCoil(LivingEntity target) {
            getNavigation().stop();
            face(target);
            float yaw = (float) Math.toDegrees(Math.atan2(target.getZ() - getZ(), target.getX() - getX())) - 90.0F;
            setYRot(yaw);
            yBodyRot = yHeadRot = yaw;
            // Se acomoda para que el centro de la espiral quede sobre el jugador
            double r = Math.toRadians(yaw);
            double x = target.getX() - ((0.173) * Math.cos(r) - (0.039) * Math.sin(r));
            double z = target.getZ() - ((0.173) * Math.sin(r) + (0.039) * Math.cos(r));
            if (level().noCollision(CaterpillarEntity.this,
                    getBoundingBox().move(x - getX(), target.getY() - getY(), z - getZ()))) {
                teleportTo(x, target.getY(), z);
            }
            held = target.position();
            target.stopRiding();
            play(Anim.COIL, false);
            switchTo(Mode.COIL);
        }

        private void coil(LivingEntity target) {
            if (isOnFire()) {
                held = null;
                coilReadyAt = tickCount + 200;
                play(Anim.COIL_CANCEL, false);
                switchTo(Mode.CANCEL);
                return;
            }
            if (held == null || target.distanceToSqr(held) > 64.0D) {
                switchTo(Mode.CHASE);   // lo sacaron por comando o similar
                return;
            }
            getNavigation().stop();
            target.setDeltaMovement(Vec3.ZERO);
            if (target instanceof ServerPlayer player) {
                player.connection.teleport(held.x, held.y, held.z, 0.0F, 0.0F,
                        Set.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT));
            } else {
                target.teleportTo(held.x, held.y, held.z);
            }
            // Daño progresivo cada segundo: 3, 5, 7 ... hasta el daño base
            if (ticks % 20 == 0) {
                float max = (float) getAttributeValue(Attributes.ATTACK_DAMAGE);
                target.hurt(damageSources().mobAttack(CaterpillarEntity.this),
                        Math.min(max, 1.0F + ticks / 10.0F));
            }
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 3, state -> {
            int now = entityData.get(STATE);
            if (now != shownState) {
                shownState = now;
                state.getController().forceAnimationReset();
                state.getController().setAnimationSpeed(fast() ? FAST : 1.0F);
            }
            state.getController().setAnimation(anim().raw);
            return PlayState.CONTINUE;
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
