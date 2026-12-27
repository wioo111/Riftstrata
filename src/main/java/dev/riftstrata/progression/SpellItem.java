package dev.riftstrata.progression;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class SpellItem extends Item {
    enum Spell {
        AMETHYST(5, 12, 160), STARLIGHT(12, 20, 230), WING(20, 90, 180), IRIS(25, 160, 160);
        final int cost, cooldown, durability;

        Spell(int cost, int cooldown, int durability) {
            this.cost = cost;
            this.cooldown = cooldown;
            this.durability = durability;
        }
    }

    // Both projectile staffs share the same short-lived per-caster guard. A
    // synchronous Forge entity/sound callback must not start another bolt cast.
    private static final Set<UUID> ACTIVE_BOLT_CASTS = ConcurrentHashMap.newKeySet();
    private static final int NIGHT_VISION_TICKS = 1200, NIGHT_VISION_COOLDOWN = 1800;
    private final Spell spell;

    SpellItem(Spell spell) {
        super(new Properties().durability(spell.durability).rarity(spell == Spell.AMETHYST ? Rarity.UNCOMMON : Rarity.RARE));
        this.spell = spell;
    }

    boolean damages() { return spell == Spell.AMETHYST || spell == Spell.STARLIGHT; }

    @Override public int getEnchantmentValue() { return 17; }
    @Override public boolean isEnchantable(ItemStack stack) { return true; }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(getDescriptionId() + ".hint").withStyle(ChatFormatting.GRAY));
        float seconds = spell.cooldown / 20F;
        tooltip.add(Component.translatable("riftstrata.progression.spell_cost",
            PlayerProgression.castCost(stack, spell.cost), seconds == (int) seconds
                ? Integer.toString((int) seconds) : Float.toString(seconds)).withStyle(ChatFormatting.AQUA));
        if (spell == Spell.IRIS) {
            tooltip.add(Component.translatable("riftstrata.progression.iris_night").withStyle(ChatFormatting.GRAY));
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level world, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (damages() && player instanceof ServerPlayer caster)
            return useBolt(world, caster, hand, stack);
        if (player.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
        if (player instanceof ServerPlayer caster) {
            if (spell == Spell.WING) {
                String refusal = wingRefusal(caster.onGround(), caster.isInWaterOrBubble(), caster.isPassenger(),
                    caster.getAbilities().flying, () -> PlayerProgression.wingReady(caster));
                if (refusal != null) {
                    caster.displayClientMessage(Component.translatable(refusal), true);
                    return InteractionResultHolder.fail(stack);
                }
            }
            boolean nightVision = spell == Spell.IRIS && caster.isCrouching();
            var level = caster.serverLevel();
            if (nightVision) {
                // The old Night Iris is free; upgrading preserves its utility even at 20 maximum MP.
                var existing = caster.getEffect(MobEffects.NIGHT_VISION);
                if (caster.isSpectator() || existing != null && (existing.isInfiniteDuration() || existing.getDuration() >= NIGHT_VISION_TICKS)) {
                    if (!caster.isSpectator())
                        caster.displayClientMessage(Component.translatable("riftstrata.progression.iris_already_lit"), true);
                    return InteractionResultHolder.fail(stack);
                }
                if (!caster.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, NIGHT_VISION_TICKS, 0)))
                    return InteractionResultHolder.fail(stack);
                // Both modes lock the same ItemCooldowns entry, including switching copies or hands.
                caster.getCooldowns().addCooldown(this, NIGHT_VISION_COOLDOWN);
            } else {
                if (!PlayerProgression.cast(caster, stack, spell.cost, spell.cooldown))
                    return InteractionResultHolder.fail(stack);
                switch (spell) {
                    case AMETHYST, STARLIGHT -> throw new IllegalStateException("Projectile staff bypassed settlement");
                    case WING -> {
                        var look = caster.getLookAngle();
                        var horizontal = new Vec3(look.x, 0, look.z).normalize();
                        caster.setDeltaMovement(horizontal.scale(1.15).add(0, .22, 0));
                        caster.hurtMarked = true;
                        PlayerProgression.useWing(caster);
                        level.sendParticles(ParticleTypes.CLOUD, caster.getX(), caster.getY() + .35, caster.getZ(), 20, .3, .3, .3, .08);
                    }
                    case IRIS -> {
                        for (var target : level.getEntitiesOfClass(LivingEntity.class, caster.getBoundingBox().inflate(22),
                                living -> living instanceof Enemy && living.isAlive() && living.distanceToSqr(caster) <= 484))
                            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 80, 0, false, false));
                        level.sendParticles(ParticleTypes.PORTAL, caster.getX(), caster.getY() + 1, caster.getZ(), 32, .4, .5, .4, .22);
                    }
                }
            }
            level.playSound(null, caster.blockPosition(), spell == Spell.WING ? SoundEvents.PHANTOM_FLAP
                : SoundEvents.AMETHYST_BLOCK_CHIME, caster.getSoundSource(), 1, spell == Spell.STARLIGHT ? .85f : 1.45f);
            stack.hurtAndBreak(1, player, entity -> entity.broadcastBreakEvent(hand));
        }
        return InteractionResultHolder.sidedSuccess(stack, world.isClientSide());
    }

    private static String wingRefusal(boolean grounded, boolean inWater, boolean mounted,
                                      boolean flying, BooleanSupplier ready) {
        // Resolve movement-mode restrictions before suggesting a jump; report one cause at a time.
        if (mounted) return "riftstrata.progression.wing_mounted";
        if (inWater) return "riftstrata.progression.wing_water";
        if (flying) return "riftstrata.progression.wing_flying";
        if (grounded) return "riftstrata.progression.wing_ground";
        if (!ready.getAsBoolean()) return "riftstrata.progression.wing_spent";
        return null;
    }

    private InteractionResultHolder<ItemStack> useBolt(Level world, ServerPlayer caster, InteractionHand hand, ItemStack stack) {
        UUID id = caster.getUUID();
        if (!ACTIVE_BOLT_CASTS.add(id)) return InteractionResultHolder.fail(caster.getItemInHand(hand));
        try {
            boolean accepted = settleBolt(world, caster, hand, stack);
            // ServerPlayerGameMode may write the returned stack back into the
            // hand. Preserve any actual replacement made by a Forge callback,
            // including a replacement made while discarding the failed bolt.
            ItemStack current = caster.getItemInHand(hand);
            return accepted ? InteractionResultHolder.sidedSuccess(current, false) : InteractionResultHolder.fail(current);
        } finally {
            ACTIVE_BOLT_CASTS.remove(id);
        }
    }

    private boolean validBoltContext(Level world, ServerLevel level, ServerPlayer caster, InteractionHand hand,
                                     ItemStack stack, ItemStack snapshot) {
        return !stack.isEmpty() && stack.is(this) && ItemStack.matches(stack, snapshot)
            && world == level && caster.level() == level && caster.isAlive() && !caster.isRemoved() && !caster.isSpectator()
            && level.getEntity(caster.getUUID()) == caster && caster.getItemInHand(hand) == stack
            && !caster.getCooldowns().isOnCooldown(this);
    }

    private static boolean registeredBolt(ServerLevel level, ServerPlayer caster, MagicBolt bolt) {
        return !bolt.isRemoved() && bolt.level() == level && bolt.getOwner() == caster
            && level.getEntity(bolt.getUUID()) == bolt;
    }

    private boolean checkBoltMana(ServerPlayer caster, ItemStack stack) {
        if (PlayerProgression.checkCastMana(caster, stack, spell.cost)) return true;
        SpellPresentation.manaDenied(caster);
        return false;
    }

    private boolean settleBolt(Level world, ServerPlayer caster, InteractionHand hand, ItemStack stack) {
        var level = caster.serverLevel();
        ItemStack snapshot = stack.copy();
        if (!validBoltContext(world, level, caster, hand, stack, snapshot) || !checkBoltMana(caster, stack))
            return false;

        boolean star = spell == Spell.STARLIGHT;
        var bolt = new MagicBolt(level, caster, star, ProgressionContent.spellDamage(caster, stack, star ? 11 : 6),
            EnchantmentHelper.getItemEnchantmentLevel(ProgressionContent.LEECH.get(), stack));
        boolean settled = false;
        try {
            bolt.shootFromRotation(caster, caster.getXRot(), caster.getYRot(), 0, star ? 1.6f : 1.15f, 0);
            if (!validBoltContext(world, level, caster, hand, stack, snapshot) || !checkBoltMana(caster, stack))
                return false;
            if (!level.addFreshEntity(bolt) || !registeredBolt(level, caster, bolt))
                return false;
            // EntityJoinLevelEvent and onAddedToWorld are synchronous. Recheck
            // the actual same hand/caster and funds after they return; never
            // restore inventory, cooldowns or mana modified by another action.
            if (!validBoltContext(world, level, caster, hand, stack, snapshot) || !checkBoltMana(caster, stack)
                    || !registeredBolt(level, caster, bolt))
                return false;
            if (!PlayerProgression.cast(caster, stack, spell.cost, spell.cooldown)) {
                if (!caster.isSpectator() && !caster.getCooldowns().isOnCooldown(this)
                        && !PlayerProgression.canConsumeMana(caster, PlayerProgression.castCost(stack, spell.cost)))
                    SpellPresentation.manaDenied(caster);
                return false;
            }
            settled = true;
            SpellPresentation.release(level, caster, hand, star);
            level.playSound(null, caster.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                caster.getSoundSource(), 1, star ? .85f : 1.45f);
            stack.hurtAndBreak(1, caster, entity -> entity.broadcastBreakEvent(hand));
            return true;
        } finally {
            // Do not search/delete by UUID: callbacks may own another entity.
            // No general rollback after actual mana/cooldown settlement.
            if (!settled && !bolt.isRemoved()) bolt.discard();
        }
    }
}
