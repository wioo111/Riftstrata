package dev.riftstrata.world.abyss;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.GeodeConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.placement.*;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Conservative reservation of possible exact stock geodes before a new wreck start is admitted.
 * No feature execution or live chunk access. No state persists across native planning calls.
 * An uncertain feature roster/configuration cannot certify a candidate. */
final class WreckGeodeReservation {
    private static final ResourceLocation GEODE=new ResourceLocation("minecraft","amethyst_geode");
    private static final int REACH=17; // stock scan offsets -16..16, plus one adjacent bud cell
    private WreckGeodeReservation(){}

    private static GeodeConfiguration stockConfiguration(){
        return new GeodeConfiguration(new GeodeBlockSettings(
            BlockStateProvider.simple(Blocks.AIR),BlockStateProvider.simple(Blocks.AMETHYST_BLOCK),
            BlockStateProvider.simple(Blocks.BUDDING_AMETHYST),BlockStateProvider.simple(Blocks.CALCITE),
            BlockStateProvider.simple(Blocks.SMOOTH_BASALT),
            List.of(Blocks.SMALL_AMETHYST_BUD.defaultBlockState(),Blocks.MEDIUM_AMETHYST_BUD.defaultBlockState(),
                Blocks.LARGE_AMETHYST_BUD.defaultBlockState(),Blocks.AMETHYST_CLUSTER.defaultBlockState()),
            BlockTags.FEATURES_CANNOT_REPLACE,BlockTags.GEODE_INVALID_BLOCKS),
            new GeodeLayerSettings(1.7,2.2,3.2,4.2),new GeodeCrackSettings(.95,2.0,2),
            .35,.083,true,UniformInt.of(4,6),UniformInt.of(3,4),UniformInt.of(1,2),-16,16,.05,1);
    }
    private static boolean isGeode(ConfiguredFeature<?,?> f){
        return f.feature()==Feature.GEODE||f.config() instanceof GeodeConfiguration;
    }
    private static OptionalInt featureIndex(Structure.GenerationContext c){
        if(c.chunkGenerator().getClass()!=NoiseBasedChunkGenerator.class
            ||!((NoiseBasedChunkGenerator)c.chunkGenerator()).generatorSettings().is(NoiseGeneratorSettings.OVERWORLD))return OptionalInt.empty();
        var placed=c.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        var configured=c.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);
        var pk=ResourceKey.create(Registries.PLACED_FEATURE,GEODE);
        var ck=ResourceKey.create(Registries.CONFIGURED_FEATURE,GEODE);
        var ph=placed.getHolder(pk).orElse(null);var ch=configured.getHolder(ck).orElse(null);
        if(ph==null||ch==null)return OptionalInt.empty();
        var stock=ph.value();var conf=ch.value();
        if(!stock.feature().is(ck)||stock.feature().value()!=conf||conf.feature()!=Feature.GEODE
            ||conf.config().getClass()!=GeodeConfiguration.class)return OptionalInt.empty();
        // The exact registered geode must be the only direct geode definition.
        if(configured.size()>8192||placed.size()>8192)return OptionalInt.empty();
        for(var e:configured.entrySet())if(isGeode(e.getValue())&&(!e.getKey().equals(ck)||e.getValue()!=conf))return OptionalInt.empty();
        for(var e:placed.entrySet())if(isGeode(e.getValue().feature().value())&&(!e.getKey().equals(pk)||e.getValue()!=stock))return OptionalInt.empty();
        var ops=RegistryOps.create(JsonOps.INSTANCE,c.registryAccess());
        Optional<JsonElement> actual=GeodeConfiguration.CODEC.encodeStart(ops,(GeodeConfiguration)conf.config()).result();
        Optional<JsonElement> expected=GeodeConfiguration.CODEC.encodeStart(ops,stockConfiguration()).result();
        if(actual.isEmpty()||!actual.equals(expected))return OptionalInt.empty();
        var modifiers=List.<PlacementModifier>of(RarityFilter.onAverageOnceEvery(24),InSquarePlacement.spread(),
            HeightRangePlacement.uniform(VerticalAnchor.aboveBottom(6),VerticalAnchor.absolute(30)),BiomeFilter.biome());
        var want=new PlacedFeature(stock.feature(),modifiers);
        actual=PlacedFeature.DIRECT_CODEC.encodeStart(ops,stock).result();
        expected=PlacedFeature.DIRECT_CODEC.encodeStart(ops,want).result();
        if(actual.isEmpty()||!actual.equals(expected))return OptionalInt.empty();

        var biomes=List.copyOf(c.biomeSource().possibleBiomes());
        if(biomes.isEmpty()||biomes.size()>512)return OptionalInt.empty();
        // Same frozen generator-biome roster and order used by the native sorter.
        // Refuse duplicate/geode alias membership or nested geode definitions.
        var seen=Collections.newSetFromMap(new IdentityHashMap<PlacedFeature,Boolean>());
        int step=GenerationStep.Decoration.LOCAL_MODIFICATIONS.ordinal();
        int memberships=0,nestedVisits=0;
        for(var biome:biomes){
            var lists=c.chunkGenerator().getBiomeGenerationSettings(biome).features();
            if(lists.size()>GenerationStep.Decoration.values().length)return OptionalInt.empty();
            int occurrences=0;
            for(int j=0;j<lists.size();j++){
                var set=lists.get(j);if(set.size()>4096)return OptionalInt.empty();
                for(var h:set){
                    if(++memberships>32768)return OptionalInt.empty();
                    var f=h.value();
                    if(f==stock){if(j!=step||!h.is(pk)||++occurrences!=1)return OptionalInt.empty();}
                    else if(isGeode(f.feature().value()))return OptionalInt.empty();
                    if(seen.add(f)){
                        if(seen.size()>4096)return OptionalInt.empty();
                        // ConfiguredFeature.getFeatures includes itself and nested feature configs.
                        // A bounded metadata walk rejects an indirect or foreign geode too.
                        try(var nested=f.getFeatures()){
                            var it=nested.iterator();int count=0;
                            while(it.hasNext()){
                                var v=it.next();
                                if(++nestedVisits>32768||++count>4096||isGeode(v)&&(f!=stock||v!=conf||count!=1))return OptionalInt.empty();
                            }
                        }
                    }
                }
            }
        }
        var roster=FeatureSorter.buildFeaturesPerStep(biomes,b->c.chunkGenerator().getBiomeGenerationSettings(b).features(),true);
        if(roster.size()<=step)return OptionalInt.empty();int index=-1;
        for(int j=0;j<roster.size();j++){
            var fs=roster.get(j).features();
            for(int i=0;i<fs.size();i++)if(fs.get(i)==stock){
                if(j!=step||index!=-1)return OptionalInt.empty();index=i;
            }
        }
        if(index<0||roster.get(step).indexMapping().applyAsInt(stock)!=index)return OptionalInt.empty();
        return OptionalInt.of(index);
    }

    static Optional<List<BoundingBox>> possible(Structure.GenerationContext c,List<BlockPos> offsets){
        try{
            var index=featureIndex(c);if(index.isEmpty())return Optional.empty();
            var template=c.structureTemplateManager().get(LargeWreckStructure.ASSET).orElse(null);
            if(template==null||!template.getSize().equals(new net.minecraft.core.Vec3i(88,34,33))||offsets.size()!=17)return Optional.empty();
            // Union of all existing rotated hulls and offsets. The exact writer's feet
            // and additional shafts/exit columns must stay within that horizontal hull;
            // the actual relation proves these per-candidate, including min-height feet.
            int cx=c.chunkPos().getMiddleBlockX(),cz=c.chunkPos().getMiddleBlockZ();
            int minX=Integer.MAX_VALUE,minZ=Integer.MAX_VALUE,maxX=Integer.MIN_VALUE,maxZ=Integer.MIN_VALUE;
            for(var offset:offsets)for(var turn:Rotation.values()){
                var anchor=StructureTemplate.transform(new BlockPos(43,0,16),Mirror.NONE,turn,BlockPos.ZERO);
                int ox=Math.addExact(Math.subtractExact(cx,anchor.getX()),offset.getX());
                int oz=Math.addExact(Math.subtractExact(cz,anchor.getZ()),offset.getZ());
                for(int x:new int[]{0,87})for(int z:new int[]{0,32}){
                    var q=StructureTemplate.transform(new BlockPos(x,0,z),Mirror.NONE,turn,BlockPos.ZERO);
                    int wx=Math.addExact(ox,q.getX()),wz=Math.addExact(oz,q.getZ());
                    minX=Math.min(minX,wx);maxX=Math.max(maxX,wx);minZ=Math.min(minZ,wz);maxZ=Math.max(maxZ,wz);
                }
            }
            int x0=Math.floorDiv(Math.subtractExact(minX,REACH),16),x1=Math.floorDiv(Math.addExact(maxX,REACH),16);
            int z0=Math.floorDiv(Math.subtractExact(minZ,REACH),16),z1=Math.floorDiv(Math.addExact(maxZ,REACH),16);
            long origins=((long)x1-x0+1)*((long)z1-z0+1);
            if(origins<1||origins>169)return Optional.empty();
            var ctx=new WorldGenerationContext(c.chunkGenerator(),c.heightAccessor());
            int y0=VerticalAnchor.aboveBottom(6).resolveY(ctx),y1=VerticalAnchor.absolute(30).resolveY(ctx);
            if(y0>y1||y0<c.heightAccessor().getMinBuildHeight()||y1>=c.heightAccessor().getMaxBuildHeight())return Optional.empty();
            int step=GenerationStep.Decoration.LOCAL_MODIFICATIONS.ordinal();
            var random=new WorldgenRandom(new XoroshiroRandomSource(0L));var envelopes=new ArrayList<BoundingBox>();
            for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++){
                int bx=Math.multiplyExact(x,16),bz=Math.multiplyExact(z,16);
                long decoration=random.setDecorationSeed(c.seed(),bx,bz);
                random.setFeatureSeed(decoration,index.getAsInt(),step);
                if(random.nextFloat()>=1F/24F)continue;
                int gx=Math.addExact(bx,random.nextInt(16)),gz=Math.addExact(bz,random.nextInt(16));
                int gy=Mth.randomBetweenInclusive(random,y0,y1);
                // BiomeFilter can only omit the feature; retain the possible envelope.
                envelopes.add(new BoundingBox(Math.subtractExact(gx,REACH),Math.subtractExact(gy,REACH),Math.subtractExact(gz,REACH),
                    Math.addExact(gx,REACH),Math.addExact(gy,REACH),Math.addExact(gz,REACH)));
            }
            return Optional.of(List.copyOf(envelopes));
        }catch(RuntimeException|LinkageError|StackOverflowError unavailable){return Optional.empty();}
    }
}
