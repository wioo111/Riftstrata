package dev.riftstrata.world.wildlife;

import dev.riftstrata.encounter.BloodNight;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;

/** Bounded effects of one actual moving wraith. No separate spectral system. */
final class WraithPresence {
    // Local to this loaded ghost. No player references, world index or save changes.
    private static final int HUM_INTERVAL=120;
    private WraithPresence() {}

    /** Sole call from the existing Wraith server AI, never from all-entity ticking. */
    static void tick(LongNightBeast.Wraith ghost) {
        if (!(ghost.level() instanceof ServerLevel world) || !ghost.isAlive()
                || !world.hasChunkAt(ghost.blockPosition())) return;
        double dx=ghost.getX()-ghost.xo, dz=ghost.getZ()-ghost.zo;
        // No ghost trail during idle hovering, loading, teleportation or dimension change.
        double speed=dx*dx+dz*dz;
        if (!(speed>=.0036 && speed<=1.0)) return;
        int phase=Math.floorMod(ghost.tickCount+ghost.getId(),HUM_INTERVAL);
        if (phase%12!=0) return;
        double x=ghost.getX()-dx*1.5,z=ghost.getZ()-dz*1.5,y=ghost.getY()+.32;
        if (world.hasChunkAt(BlockPos.containing(x,y,z)))
            world.sendParticles(ParticleTypes.CLOUD,x,y,z,2,.08,.04,.08,.002);

        // One drift budget. An actual hidden approach can move the hum onto
        // this mist pulse rather than miss a chase shorter than six seconds.
        long now=world.getGameTime();
        if (now<ghost.nextHum) return;
        if (phase!=0) {
            if (now<ghost.nextCheck || !(ghost.getTarget() instanceof ServerPlayer p)
                    || !closing(ghost,p,dx,dz)) return;
            // Spend even a failed scene check. No scan for potential witnesses.
            ghost.nextCheck=now+HUM_INTERVAL;
            if (!openApproach(world,ghost,p)) return;
        }
        ghost.nextHum=now+HUM_INTERVAL;
        ghost.cue("drift",.42f);
    }

    private static boolean closing(LongNightBeast.Wraith ghost,ServerPlayer p,double dx,double dz) {
        if (ghost.getSpawnType()!=MobSpawnType.NATURAL || ghost.isPersistenceRequired()
                || ghost.requiresCustomPersistence() || ghost.hasRestriction() || ghost.isNoAi()
                || ghost.isSilent() || !ghost.isInvisible() || ghost.hasEffect(MobEffects.INVISIBILITY)
                || ghost.preparing() || ghost.recovering() || ghost.hurtTime>0 || ghost.isPassenger()
                || !ghost.onGround() || ghost.isInWater() || ghost.getNavigation().isDone()
                || p.level()!=ghost.level() || Math.abs(ghost.getY()-ghost.yo)>1.25) return false;
        double range=ghost.distanceToSqr(p);
        // Actual displacement toward the current target. Stay outside the
        // near reveal and inside the authored follow and native sound ranges.
        return range>=64 && range<=225
            && dx*(p.getX()-ghost.getX())+dz*(p.getZ()-ghost.getZ())>0;
    }

    private static boolean openApproach(ServerLevel world,LongNightBeast.Wraith ghost,ServerPlayer p) {
        if (!world.isNight() || !EverydayWildContact.ordinaryNightListener(p)
                || BloodNight.hasSpawnMarker(ghost) || BloodNight.phase(world)!=BloodNight.Phase.NONE) return false;
        BlockPos a=ghost.blockPosition(), b=p.blockPosition();
        // Near a chunk edge the vanilla quart-biome lookup may read its
        // neighbor. Guard both endpoints and the entire sight ray first.
        for (int cx=(Math.min(a.getX(),b.getX())-3)>>4;cx<=((Math.max(a.getX(),b.getX())+3)>>4);cx++)
            for (int cz=(Math.min(a.getZ(),b.getZ())-3)>>4;cz<=((Math.max(a.getZ(),b.getZ())+3)>>4);cz++)
                if (world.getChunkSource().getChunkNow(cx,cz)==null) return false;
        return openGrassland(world,a) && openGrassland(world,b) && ghost.hasLineOfSight(p);
    }

    private static boolean openGrassland(ServerLevel world,BlockPos pos) {
        if (!world.getWorldBorder().isWithinBounds(pos) || world.isOutsideBuildHeight(pos.below())
                || world.isOutsideBuildHeight(pos.above()) || !world.canSeeSky(pos)
                || world.getBrightness(LightLayer.BLOCK,pos)!=0
                || world.getBrightness(LightLayer.BLOCK,pos.above())!=0) return false;
        // Conservative even for abandoned villages and ruins. Read only the
        // local chunk maps; never resolve or load a referenced structure.
        var chunk=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null || chunk.hasAnyStructureReferences() || !chunk.getAllStarts().isEmpty()
                || !chunk.getFluidState(pos).isEmpty()) return false;
        var floor=chunk.getBlockState(pos.below());
        if (!floor.is(Blocks.GRASS_BLOCK)&&!floor.is(Blocks.DIRT)&&!floor.is(Blocks.COARSE_DIRT)) return false;
        var biome=world.getBiome(pos);
        return (biome.is(Biomes.PLAINS)||biome.is(Biomes.SUNFLOWER_PLAINS)) && !world.isVillage(pos);
    }
    /** Call when actual announce reveals it, before existing 22-tick release. */
    static void manifested(LongNightBeast.Wraith ghost) {
        if (ghost.level() instanceof ServerLevel && ghost.isAlive() && !ghost.isInvisible())
            ghost.cue("manifest",.68f);
    }
}
