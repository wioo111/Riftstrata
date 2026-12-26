package dev.riftstrata.world.longnight;

import dev.riftstrata.Riftstrata;
import dev.riftstrata.client.MerchantRouteStatusClient;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Optional S2C text only. Existing progression/merchant packet protocols stay unchanged. */
@Mod.EventBusSubscriber(modid=Riftstrata.ID,bus=Mod.EventBusSubscriber.Bus.MOD)
public final class MerchantRouteStatusNetwork {
    private static final String VERSION="1";
    private static final AtomicLong SESSIONS=new AtomicLong();
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
        new ResourceLocation(Riftstrata.ID,"merchant_route_status"),()->VERSION,
        MerchantRouteStatusNetwork::compatible,MerchantRouteStatusNetwork::compatible);
    private MerchantRouteStatusNetwork(){}
    private static boolean compatible(String remote){
        return VERSION.equals(remote)||NetworkRegistry.ABSENT.version().equals(remote)||NetworkRegistry.ACCEPTVANILLA.equals(remote);
    }
    public record View(int menuId,long session,@Nullable Component text){}
    @SubscribeEvent public static void setup(FMLCommonSetupEvent event){
        event.enqueueWork(()->CHANNEL.messageBuilder(View.class,0,NetworkDirection.PLAY_TO_CLIENT)
            .encoder((view,buf)->{
                buf.writeVarInt(view.menuId());buf.writeVarLong(view.session());
                buf.writeBoolean(view.text()!=null);if(view.text()!=null)buf.writeComponent(view.text());
            })
            .decoder(buf->new View(buf.readVarInt(),buf.readVarLong(),buf.readBoolean()?buf.readComponent():null))
            .consumerMainThread((view,context)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->MerchantRouteStatusClient.accept(view)))
            .add());
    }
    static long nextSession(){return SESSIONS.incrementAndGet();}
    static boolean present(ServerPlayer player){
        return player.connection!=null&&player.connection.isAcceptingMessages()&&CHANNEL.isRemotePresent(player.connection.connection);
    }
    static void send(ServerPlayer player,int id,long session,@Nullable Component text){
        if(present(player))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new View(id,session,text));
    }
}
