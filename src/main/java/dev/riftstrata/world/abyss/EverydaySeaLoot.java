package dev.riftstrata.world.abyss;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.common.loot.LootModifier;

/** Native Forge authoritative fishing result only; no reward is granted from the copied event list. */
public final class EverydaySeaLoot extends LootModifier {
    public static final Codec<EverydaySeaLoot> CODEC=RecordCodecBuilder.create(i->codecStart(i).apply(i,EverydaySeaLoot::new));
    private EverydaySeaLoot(LootItemCondition[] conditions){super(conditions);}
    @Override public Codec<? extends IGlobalLootModifier> codec(){return CODEC;}
    @Override protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot,LootContext context){return EverydaySeaContact.authoritativeFishLoot(loot,context);}
}
