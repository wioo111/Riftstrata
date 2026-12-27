package dev.riftstrata.world.wayfinding;

import dev.riftstrata.world.longnight.VillageWaypointTrades;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;

/** Runs before vanilla moves a result or takes either payment. Vanilla owns all transfers. */
public final class WayfindingMerchantCheckout {
    private WayfindingMerchantCheckout(){}
    private static final java.util.Map<Player,Integer> LAST_DENIAL=new java.util.WeakHashMap<>();
    /** Vanilla moves the displayed stack, but onTake debits the active offer.
     * Require the very same native row and result, including map ID, anchor and survey root. */
    private static boolean sameOffer(ItemStack out,Player player){
        if(out.getTagElement(VillageWayfinding.MAP_TAG)==null)return true;
        if(!(player.containerMenu instanceof MerchantMenu menu)||menu.getSlot(2).getItem()!=out
                ||!(menu.getSlot(2).container instanceof MerchantContainer inputs))return false;
        var row=inputs.getActiveOffer();
        if(row==null||row.isOutOfStock()||!menu.getOffers().contains(row)||!ItemStack.matches(out,row.getResult()))return false;
        var a=inputs.getItem(0);
        var b=inputs.getItem(1);
        return row.satisfiedBy(a,b)||row.satisfiedBy(b,a);
    }
    public static boolean mayPickup(ItemStack out,Player player){
        if(!(player.level() instanceof ServerLevel level)||currentlySaleable(level,out)&&sameOffer(out,player))return true;
        // Explicit native trade action only, never the background row probe.
        // This queues the existing bounded survey and takes neither payment.
        if(player instanceof net.minecraft.server.level.ServerPlayer buyer&&!(buyer instanceof net.minecraftforge.common.util.FakePlayer)
                &&buyer.containerMenu instanceof MerchantMenu menu&&menu.getSlot(2).getItem()==out){
            Integer last=LAST_DENIAL.get(buyer);
            if(last==null||buyer.tickCount<last||buyer.tickCount-last>=100){
                LAST_DENIAL.put(buyer,buyer.tickCount);
                var target=VillageWayfinding.mapTarget(out);
                var route=VillageWayfinding.routeFor(target);
                if(route!=null){
                    var origin=sameOffer(out,buyer)?VillageWaypointTrades.currentCheckoutOrigin(level,buyer,menu):null;
                    var clue=net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.sign."+route.clue());
                    // A missing/stale watch or mismatched native row permits no survey or reopen claim.
                    if(origin==null){
                        buyer.displayClientMessage(net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.field.no_charge",
                                net.minecraft.network.chat.Component.translatable(route.shortKey()).append(" · ").append(clue)),true);
                    }else{
                        var search=Wayfinding.requestMerchant(level,origin,target);
                        // Shared rows are repaired only in a new native menu. Both reads use the same watched origin.
                        var available=VillageWayfinding.merchantChart(level,origin,target);
                        var message=available.isPresent()?net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.field.trade_refresh"):
                                net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.field.no_charge",
                                    VillageWayfinding.fieldStatus(route,search,clue));
                        buyer.displayClientMessage(message,true);
                    }
                }
            }
        }
        return false;
    }
    public static boolean currentlySaleable(ServerLevel level,ItemStack out){
        var proof=out.getTagElement(VillageWayfinding.MAP_TAG);
        if(proof==null)return out.getTag()==null||!out.getTag().contains(VillageWayfinding.MAP_TAG);
        var target=VillageWayfinding.mapTarget(out);
        if(target==null||VillageWayfinding.routeFor(target)==null
                ||!proof.contains("anchor",Tag.TAG_LONG)||!level.dimension().location().toString().equals(proof.getString("dimension")))return false;
        var at=BlockPos.of(proof.getLong("anchor"));
        if(level.isOutsideBuildHeight(at)||!level.getWorldBorder().isWithinBounds(at)
                ||!WayfindingMapMarker.saleable(level,out,at))return false;
        if(VillageWayfinding.isSurvey(out))return !VillageWayfinding.isOfferUnusableForSale(level,out);
        return !proof.contains("kind")&&Wayfinding.saleEntrance(level,target,at);
    }
    public static boolean allowQuickMove(MerchantMenu menu,Player player,int index){
        return index!=2||mayPickup(menu.getSlot(2).getItem(),player);
    }
}
