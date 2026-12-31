package dev.riftstrata.world.landforms;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.riftstrata.Riftstrata;
import dev.riftstrata.world.wildlife.LongNightCreatures;
import dev.riftstrata.world.wildlife.WildCreatures;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import net.minecraftforge.common.world.BiomeModifier;
import net.minecraftforge.common.world.ForgeBiomeModifiers.AddSpawnsBiomeModifier;
import net.minecraftforge.common.world.ModifiableBiomeInfo;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Own the original tag-driven surface-wraith budget at biome loading and
 * the native pre-draw candidate list.
 * Preserve Forge's ADD semantics, including external biome tag changes and
 * resource replacement, and let REMOVE remove any candidate normally.
 */
@Mod.EventBusSubscriber(modid=Riftstrata.ID)
public final class GrasslandNightSource implements BiomeModifier {
    private static final Codec<List<SpawnerData>> SPAWNERS =
        new ExtraCodecs.EitherCodec<>(SpawnerData.CODEC.listOf(),SpawnerData.CODEC).xmap(
            choice->choice.map(rows->rows,List::of), Either::left);
    private static final Codec<GrasslandNightSource> CODEC=RecordCodecBuilder.create(i->i.group(
        Biome.LIST_CODEC.fieldOf("biomes").forGetter(s->s.source.biomes()),
        SPAWNERS.fieldOf("spawners").forGetter(s->s.source.spawners())
    ).apply(i,GrasslandNightSource::new));
    private static final TagKey<Biome> GRASSLAND=TagKey.create(Registries.BIOME,
        new ResourceLocation("riftstrata","long_night_grassland"));
    private static final TagKey<Biome> OLD_DOG=TagKey.create(Registries.BIOME,
        new ResourceLocation("riftstrata","corpse_dog_dry_surface"));
    private final AddSpawnsBiomeModifier source;
    // Registry decoding occurs after entity registration. The same owned
    // SpawnerData identity is inserted into each matching source builder.
    private final SpawnerData dog;
    private final OwnedWraithBudget budget;
    private final SpawnerData watchman;

    // Exactly one identity per decoded source, shared by selection and the
    // native membership recheck. The original 72-weight row stays in the biome.
    private static final class OwnedWraithBudget extends SpawnerData {
        final SpawnerData wraith, watchman;
        OwnedWraithBudget(){
            super(LongNightCreatures.type("wraith"),72,1,1);
            wraith=new SpawnerData(type,60,1,1);
            watchman=new SpawnerData(WildCreatures.LAMPLESS_WATCHMAN.get(),12,1,1);
        }
    }
    private GrasslandNightSource(HolderSet<Biome> biomes,List<SpawnerData> spawners){
        source=new AddSpawnsBiomeModifier(biomes,spawners);
        dog=new SpawnerData(WildCreatures.CORPSE_DOG.get(),60,1,1);
        budget=new OwnedWraithBudget();
        watchman=budget.watchman;
    }
    static Codec<GrasslandNightSource> codecValue(){return CODEC;}
    @Override public Codec<? extends BiomeModifier> codec(){return CODEC;}

    private SpawnerData exactAuthoredWraith(){
        if(source.spawners().size()!=1)return null;
        var row=source.spawners().get(0);
        return row.type==LongNightCreatures.type("wraith")
            &&row.getWeight().asInt()==144&&row.minCount==1&&row.maxCount==2?row:null;
    }
    private static int uniqueOwnedIndex(List<SpawnerData> rows, SpawnerData owner){
        int result=-1;
        for(int i=0;i<rows.size();i++){
            var row=rows.get(i);
            if(row.type!=owner.type)continue;
            if(result!=-1||row!=owner)return -1;
            result=i;
        }
        return result;
    }
    @Override public void modify(Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder){
        // This delegates original tag/list matching and every authored input row unchanged.
        source.modify(biome,phase,builder);
        if(!source.biomes().contains(biome))return;
        if(!(biome.is(Biomes.PLAINS)||biome.is(Biomes.SUNFLOWER_PLAINS))
            ||!biome.is(GRASSLAND)||biome.is(OLD_DOG))return;
        var wraith=exactAuthoredWraith();
        if(wraith==null)return; // explicitly edited or multi-row source is external intent
        if(phase!=Phase.ADD&&phase!=Phase.AFTER_EVERYTHING)return;
        var rows=builder.getMobSpawnSettings().getSpawner(MobCategory.MONSTER);
        if(phase==Phase.ADD){
            if(uniqueOwnedIndex(rows,wraith)>=0&&rows.stream().noneMatch(row->row.type==dog.type)){
                rows.add(dog);
                // Provisional ADD participates in ordinary Forge REMOVE.
                if(rows.stream().noneMatch(row->row.type==watchman.type))rows.add(watchman);
            }
            return;
        }
        int wraithIndex=uniqueOwnedIndex(rows,wraith);
        int dogIndex=uniqueOwnedIndex(rows,dog);
        if(wraithIndex<0||dogIndex<0){
            // A normal REMOVE, replacement, or unrelated duplicate wins.
            // Only cancel this codec's own provisional candidate; no entities exist yet.
            rows.removeIf(row->row==dog||row==watchman);
            return;
        }
        // The provisional watchman existed only to honor ordinary REMOVE.
        // Never leave it in the normal biome table or under another source.
        boolean watchmanAllowed=uniqueOwnedIndex(rows,watchman)>=0;
        // Replace while the recorded wraith index is still valid, even if an
        // earlier modifier moved our provisional watchman ahead of it.
        rows.set(wraithIndex,watchmanAllowed?budget:new SpawnerData(wraith.type,72,1,1));
        rows.removeIf(row->row==watchman);
    }

    /** Only the codec-owned budget in the actual native pre-draw list.
     * No structure lookup, no entity placement hook, no day/cave list edit.
     * A previously removed/replaced/duplicated source is left untouched. */
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void candidates(LevelEvent.PotentialSpawns event){
        if(event.getMobCategory()!=MobCategory.MONSTER
                ||!(event.getLevel() instanceof ServerLevel level)
                ||!level.getServer().isSameThread()||!level.dimension().equals(Level.OVERWORLD)
                ||!level.isNight())return;
        OwnedWraithBudget owned=null;
        var rows=event.getSpawnerDataList();
        for(var row:rows)if(row instanceof OwnedWraithBudget candidate){
            if(owned!=null)return;
            owned=candidate;
        }
        if(owned==null||uniqueOwnedIndex(rows,owned)<0)return;
        for(var row:rows)if(row.type==owned.watchman.type)return;
        var pos=event.getPos();
        if(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null
                ||!level.canSeeSky(pos))return;
        if(event.removeSpawnerData(owned)){
            event.addSpawnerData(owned.wraith);
            event.addSpawnerData(owned.watchman);
        }
    }
}
