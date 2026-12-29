package dev.riftstrata.world.reshape;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.CaveVinesBlock;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.util.random.SimpleWeightedRandomList;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.util.valueproviders.WeightedListInt;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
import java.util.List;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.BlockColumnConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.GeodeConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.MultifaceGrowthConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.UnderwaterMagmaConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.WeightedStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RandomizedIntStateProvider;
import net.minecraft.world.level.material.Fluids;

/** Exact authored-body decoration conflicts in a new native owned Mine.
 * Does not authorize ordinary replacement, native stock, old/user blocks,
 * route/support expansion, block entities, or any out-of-owner cell. */
final class MineFreshDecoration {
    private final WorldGenRegion region;
    private final ProtoChunk chunk;
    private final boolean stockFresh;
    private Boolean vine;
    private PlacedFeature vinePlacement;
    private Boolean lichen;
    private PlacedFeature lichenPlacement;
    private static ResourceLocation id(String n){return new ResourceLocation("minecraft",n);}
    MineFreshDecoration(WorldGenRegion region,ProtoChunk chunk,ChunkGenerator generator){
        this.region=region;this.chunk=chunk;
        var level=region.getLevel();
        stockFresh=chunk.getClass()==ProtoChunk.class&&chunk.getStatus()==ChunkStatus.CARVERS
            &&!chunk.isUpgrading()&&!chunk.isOldNoiseGeneration()&&region.getCenter().equals(chunk.getPos())
            &&level.dimension().equals(Level.OVERWORLD)&&generator==level.getChunkSource().getGenerator()
            &&generator.getClass()==NoiseBasedChunkGenerator.class
            &&((NoiseBasedChunkGenerator)generator).generatorSettings().is(NoiseGeneratorSettings.OVERWORLD);
    }
    boolean exactStockTile(){return stockFresh;}
    private boolean vine(){
        if(vine!=null)return vine;
        var level=region.getLevel();var placed=level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(id("cave_vines"));
        var configured=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(id("cave_vine"));
        // Reconstruct the exact pinned vanilla bootstrap value, then compare
        // canonical codec trees. This checks provider states, weights, heights,
        // predicate, direction and prioritizeTip without any RNG or reflection.
        var body=new WeightedStateProvider(SimpleWeightedRandomList.<BlockState>builder()
            .add(Blocks.CAVE_VINES_PLANT.defaultBlockState(),4)
            .add(Blocks.CAVE_VINES_PLANT.defaultBlockState().setValue(CaveVines.BERRIES,true),1));
        var tip=new RandomizedIntStateProvider(new WeightedStateProvider(SimpleWeightedRandomList.<BlockState>builder()
            .add(Blocks.CAVE_VINES.defaultBlockState(),4)
            .add(Blocks.CAVE_VINES.defaultBlockState().setValue(CaveVines.BERRIES,true),1)),CaveVinesBlock.AGE,UniformInt.of(23,25));
        var height=new WeightedListInt(SimpleWeightedRandomList.<IntProvider>builder()
            .add(UniformInt.of(0,19),2).add(UniformInt.of(0,2),3).add(UniformInt.of(0,6),10).build());
        var nativeConfig=new BlockColumnConfiguration(List.of(BlockColumnConfiguration.layer(height,body),
            BlockColumnConfiguration.layer(ConstantInt.of(1),tip)),Direction.DOWN,BlockPredicate.ONLY_IN_AIR_PREDICATE,true);
        vine=false;
        if(placed!=null&&configured!=null&&placed.feature().value()==configured
            &&configured.feature()==Feature.BLOCK_COLUMN&&configured.config() instanceof BlockColumnConfiguration c){
            var ops=RegistryOps.create(JsonOps.INSTANCE,level.registryAccess());
            var observed=BlockColumnConfiguration.CODEC.encodeStart(ops,c).result();
            var exact=BlockColumnConfiguration.CODEC.encodeStart(ops,nativeConfig).result();
            vine=observed.isPresent()&&exact.isPresent()&&observed.get().equals(exact.get());
            if(vine)vinePlacement=placed;
        }
        return vine;
    }
    /** A complete same-column native chain, with an actual native-biome
     * membership somewhere along its contiguous typed cells. Cross-biome
     * tips are valid; a lone foreign/unsupported plant is not. No chunk request. */
    private boolean vineAt(BlockPos p,BlockState actual){
        if(!vine())return false;
        BlockPos tip=p;BlockState state=actual;int down=0;
        while(state.is(Blocks.CAVE_VINES_PLANT)){
            if(++down>=20||tip.getY()<=chunk.getMinBuildHeight())return false;
            tip=tip.below();state=chunk.getBlockState(tip);
        }
        if(!state.is(Blocks.CAVE_VINES)||!state.hasProperty(CaveVinesBlock.AGE)||state.getValue(CaveVinesBlock.AGE)<23)return false;
        boolean nativeBiome=false;int count=0;var at=tip;
        for(;count<20;count++){
            var b=chunk.getBlockState(at);
            if(count==0?!b.is(Blocks.CAVE_VINES):!b.is(Blocks.CAVE_VINES_PLANT))return false;
            if(chunk.getNoiseBiome(at.getX()>>2,at.getY()>>2,at.getZ()>>2).value().getGenerationSettings().hasFeature(vinePlacement))nativeBiome=true;
            if(at.getY()>=chunk.getMaxBuildHeight()-1)return false;
            var above=at.above();var ceiling=chunk.getBlockState(above);
            if(!ceiling.is(Blocks.CAVE_VINES_PLANT))
                return count>=down&&nativeBiome&&ceiling.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,above);
            at=above;
        }
        return false;
    }
    private boolean magma(BlockPos p){
        var level=region.getLevel();var placed=level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(id("underwater_magma"));
        var configured=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(id("underwater_magma"));
        if(placed==null||configured==null||placed.feature().value()!=configured||configured.feature()!=Feature.UNDERWATER_MAGMA
            ||!(configured.config() instanceof UnderwaterMagmaConfiguration c)
            ||c.floorSearchRange!=5||c.placementRadiusAroundFloor!=1||c.placementProbabilityPerValidPosition!=.5F)return false;
        var biome=chunk.getNoiseBiome(p.getX()>>2,p.getY()>>2,p.getZ()>>2);
        return biome.value().getGenerationSettings().hasFeature(placed);
    }
    private static boolean state(BlockStateProvider provider,BlockState expected,BlockPos p){
        return provider.getClass()==SimpleStateProvider.class&&provider.getState(null,p).equals(expected);
    }
    private boolean basalt(BlockPos p,BlockState expected){
        // Outer shell may be retained elsewhere. Replace only a certified
        // natural outer-shell cell with a solid sealed authored source cell,
        // never carve it to AIR, fluid, a partial block or a block entity.
        if(expected.isAir()||expected.hasBlockEntity()||!expected.getFluidState().isEmpty()
            ||!expected.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p))return false;
        var level=region.getLevel();var placed=level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(id("amethyst_geode"));
        var configured=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(id("amethyst_geode"));
        if(placed==null||configured==null||placed.feature().value()!=configured||configured.feature()!=Feature.GEODE
            ||!(configured.config() instanceof GeodeConfiguration g))return false;
        var layers=g.geodeBlockSettings;
        if(!state(layers.innerLayerProvider,Blocks.AMETHYST_BLOCK.defaultBlockState(),p)
            ||!state(layers.alternateInnerLayerProvider,Blocks.BUDDING_AMETHYST.defaultBlockState(),p)
            ||!state(layers.middleLayerProvider,Blocks.CALCITE.defaultBlockState(),p)
            ||!state(layers.outerLayerProvider,Blocks.SMOOTH_BASALT.defaultBlockState(),p)
            ||!chunk.getNoiseBiome(p.getX()>>2,p.getY()>>2,p.getZ()>>2).value().getGenerationSettings().hasFeature(placed))return false;
        // At most six same-supplied-chunk rays of length eight. Require an
        // actual stock outer→middle→inner OR outer→middle→outer sequence.
        for(Direction d:Direction.values()){
            boolean calcite=false;
            for(int i=1;i<=8;i++){
                var q=p.relative(d,i);if(!new ChunkPos(q).equals(chunk.getPos())||q.getY()<chunk.getMinBuildHeight()||q.getY()>=chunk.getMaxBuildHeight())break;
                var b=chunk.getBlockState(q);
                if(!calcite&&b.is(Blocks.SMOOTH_BASALT))continue;
                if(b.is(Blocks.CALCITE)){calcite=true;continue;}
                if(calcite&&(b.is(Blocks.SMOOTH_BASALT)||b.is(Blocks.AMETHYST_BLOCK)||b.is(Blocks.BUDDING_AMETHYST)))return true;
                break;
            }
        }
        return false;
    }
    /** Only the observed vanilla waterlogged growth, never arbitrary fluid or
     * waterlogged construction. The caller owns an exact dry full bypass shell. */
    private boolean lichen(){
        if(lichen!=null)return lichen;
        lichen=false;
        var level=region.getLevel();
        var placed=level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(id("glow_lichen"));
        var configured=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(id("glow_lichen"));
        if(placed==null||configured==null||placed.feature().value()!=configured
                ||configured.feature()!=Feature.MULTIFACE_GROWTH||!(configured.config() instanceof MultifaceGrowthConfiguration c))return false;
        var exactConfig=new MultifaceGrowthConfiguration((MultifaceBlock)Blocks.GLOW_LICHEN,20,false,true,true,.5F,
            HolderSet.direct(Block::builtInRegistryHolder,Blocks.STONE,Blocks.ANDESITE,Blocks.DIORITE,Blocks.GRANITE,
                Blocks.DRIPSTONE_BLOCK,Blocks.CALCITE,Blocks.TUFF,Blocks.DEEPSLATE));
        var ops=RegistryOps.create(JsonOps.INSTANCE,level.registryAccess());
        var observed=MultifaceGrowthConfiguration.CODEC.encodeStart(ops,c).result();
        var exact=MultifaceGrowthConfiguration.CODEC.encodeStart(ops,exactConfig).result();
        lichen=observed.isPresent()&&exact.isPresent()&&observed.get().equals(exact.get());
        if(lichen)lichenPlacement=placed;
        return lichen;
    }
    boolean certifyWetLichenShell(BlockPos p,BlockState actual,BlockState expected){
        if(!stockFresh||!new ChunkPos(p).equals(chunk.getPos())||!actual.is(Blocks.GLOW_LICHEN)
                ||!actual.getFluidState().is(Fluids.WATER)||!actual.getFluidState().isSource()
                ||actual.hasBlockEntity()||expected.hasBlockEntity()||!expected.getFluidState().isEmpty()
                ||!expected.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p))return false;
        try{
            if(!lichen()||!chunk.getNoiseBiome(p.getX()>>2,p.getY()>>2,p.getZ()>>2).value().getGenerationSettings().hasFeature(lichenPlacement))return false;
            boolean face=false;
            for(Direction d:Direction.values())if(MultifaceBlock.hasFace(actual,d)){
                var q=p.relative(d);
                if(!new ChunkPos(q).equals(chunk.getPos())||q.getY()<chunk.getMinBuildHeight()||q.getY()>=chunk.getMaxBuildHeight())return false;
                var support=chunk.getBlockState(q);
                if(!(support.is(Blocks.STONE)||support.is(Blocks.ANDESITE)||support.is(Blocks.DIORITE)
                        ||support.is(Blocks.GRANITE)||support.is(Blocks.DRIPSTONE_BLOCK)||support.is(Blocks.CALCITE)
                        ||support.is(Blocks.TUFF)||support.is(Blocks.DEEPSLATE))
                        ||!support.getFluidState().isEmpty()||support.hasBlockEntity()
                        ||!support.isCollisionShapeFullBlock(chunk,q))return false;
                face=true;
            }
            return face;
        }catch(RuntimeException|LinkageError unavailable){return false;}
    }
    /** Reuse the original stock vine chain proof on dry AIR, ladder,
     * or explicitly typed full masonry side/roof shell (never a footing). */
    boolean certifyRouteVine(BlockPos p,BlockState actual,BlockState expected,boolean shellRole){
        return (actual.is(Blocks.CAVE_VINES)||actual.is(Blocks.CAVE_VINES_PLANT))
            &&(expected.isAir()||expected.is(Blocks.LADDER)||shellRole&&(expected.equals(Blocks.DEEPSLATE_BRICKS.defaultBlockState())||expected.equals(Blocks.COBBLESTONE.defaultBlockState()))
                &&expected.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p))&&expected.getFluidState().isEmpty()
            &&certify(p,actual,expected);
    }
    boolean certify(BlockPos p,BlockState actual,BlockState expected){
        if(!stockFresh||!new ChunkPos(p).equals(chunk.getPos())||expected.hasBlockEntity()||actual.hasBlockEntity()||!actual.getFluidState().isEmpty())return false;
        try{
            if(actual.is(Blocks.CAVE_VINES)||actual.is(Blocks.CAVE_VINES_PLANT))return vineAt(p,actual);
            if(actual.equals(Blocks.MAGMA_BLOCK.defaultBlockState()))return magma(p);
            if(actual.equals(Blocks.SMOOTH_BASALT.defaultBlockState()))return basalt(p,expected);
            return false;
        }catch(RuntimeException|LinkageError unavailable){return false;}
    }
}
