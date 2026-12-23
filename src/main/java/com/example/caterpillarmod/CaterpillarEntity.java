package com.example.caterpillarmod;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;

public class CaterpillarEntity extends Monster implements GeoEntity {
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation CRAWL = RawAnimation.begin().thenLoop("crawl");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("run_inplace");

    private static final EntityDataAccessor<Boolean> STANDING =
            SynchedEntityData.defineId(CaterpillarEntity.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public CaterpillarEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 20;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 100.0D)      // 50 corazones
                .add(Attributes.ATTACK_DAMAGE, 15.0D)    // 7,5 corazones (30 = 15 corazones)
                .add(Attributes.MOVEMENT_SPEED, 0.23D)
                .add(Attributes.FOLLOW_RANGE, 24.0D);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new ScreamAttackGoal());
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2D, true) {
            @Override
            protected void checkAndPerformAttack(LivingEntity target, double distSqr) {
                // Solo persigue: el golpe lo hace ScreamAttackGoal
            }
        });
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8D));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    /** Ataque con animacion: el daño se aplica a la mitad del grito. */
    private class ScreamAttackGoal extends Goal {
        private int ticks;
        private int duration;
        private int readyAt;

        ScreamAttackGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean inReach(LivingEntity t) {
            return t != null && t.isAlive() && distanceToSqr(t) <= 25.0D && hasLineOfSight(t);
        }

        @Override
        public boolean canUse() {
            return tickCount >= readyAt && inReach(getTarget());
        }

        @Override
        public boolean canContinueToUse() {
            return ticks < duration;
        }

        @Override
        public boolean isInterruptable() {
            return false;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            ticks = 0;
            boolean second = random.nextBoolean();
            duration = second ? 84 : 88;
            getNavigation().stop();
            setAggressive(true);
            triggerAnim("main", second ? "scream2" : "scream");
        }

        @Override
        public void tick() {
            ticks++;
            setStanding(ticks >= duration / 4 && ticks < duration * 3 / 4);
            LivingEntity target = getTarget();
            if (target != null) getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (ticks == duration / 2 && inReach(target)) doHurtTarget(target);
        }

        @Override
        public void stop() {
            readyAt = tickCount + 20;
            setStanding(false);
        }
    }

    private void setStanding(boolean standing) {
        if (entityData.get(STANDING) != standing) entityData.set(STANDING, standing);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STANDING, false);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STANDING.equals(key)) refreshDimensions();
    }

    /** Parada mide 1 x 7; arrastrandose, 1 x 1. */
    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return entityData.get(STANDING) ? EntityDimensions.scalable(1.0F, 7.0F) : super.getDimensions(pose);
    }

    /** Evita que se asfixie al pararse bajo un techo. */
    @Override
    public boolean isInWall() {
        return !entityData.get(STANDING) && super.isInWall();
    }

    /** El cuerpo sobresale de la caja: evita que desaparezca al mirar un extremo. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(4.0D, 7.0D, 4.0D);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 5, state -> {
            if (state.isMoving()) {
                return state.setAndContinue(isAggressive() ? RUN : CRAWL);
            }
            return state.setAndContinue(IDLE);
        })
                .triggerableAnim("scream", RawAnimation.begin().thenPlay("attack_scream"))
                .triggerableAnim("scream2", RawAnimation.begin().thenPlay("attack_scream_2")));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
