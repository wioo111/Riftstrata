package dev.riftstrata.client;

import dev.riftstrata.Riftstrata;
import dev.riftstrata.world.longnight.MerchantRouteStatusNetwork.View;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** A passive caption on the native MerchantScreen, with no widgets or input handler. */
@Mod.EventBusSubscriber(modid=Riftstrata.ID,value=Dist.CLIENT)
public final class MerchantRouteStatusClient {
    private static MerchantScreen screen;
    private static long activeSession,highestSession;
    private static Component text;
    private MerchantRouteStatusClient(){}
    private static void clear(){screen=null;activeSession=0;text=null;}

    public static void accept(View view){
        var mc=Minecraft.getInstance();
        if(!(mc.screen instanceof MerchantScreen current)||mc.player==null
                ||mc.player.containerMenu!=current.getMenu()||current.getMenu().containerId!=view.menuId()
                ||view.session()<=0)return;
        if(screen==current){
            if(activeSession!=view.session())return;
        }else{
            // Native OpenScreen and this S2C packet share the ordered connection.
            // Never carry an earlier session to a different Screen/Menu object,
            // even when vanilla reuses its numeric container ID.
            if(view.session()<=highestSession||view.text()==null)return;
            clear();screen=current;activeSession=view.session();highestSession=activeSession;
        }
        text=view.text();
    }
    @SubscribeEvent public static void opening(ScreenEvent.Opening e){clear();}
    @SubscribeEvent public static void closing(ScreenEvent.Closing e){clear();}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){clear();highestSession=0;}

    // Forge posts this after the world background and before the native
    // MerchantScreen renders its panel, offer rows and tooltips.
    @SubscribeEvent public static void render(ScreenEvent.BackgroundRendered e){
        if(!(e.getScreen() instanceof MerchantScreen current))return;
        var mc=Minecraft.getInstance();
        if(current!=screen||mc.player==null||mc.player.containerMenu!=current.getMenu()){clear();return;}
        if(text==null)return;
        // Only the spare margin of the actual trade screen; never cover or
        // intercept the offer list, inventory, result, title or payment slots.
        int x=current.getGuiLeft(),width=current.getXSize(),top=current.getGuiTop(),bottom=top+current.getYSize();
        var lines=mc.font.split(text,width-12);
        int h=lines.size()*mc.font.lineHeight+6;
        int y=top-h-2;
        if(y<2)y=bottom+2;
        if(y<2||y+h>current.height-2||x<0||x+width>current.width)return;
        var g=e.getGuiGraphics();
        g.fill(x,y,x+width,y+h,0xD0202020);
        int row=y+3;
        for(var line:lines){
            g.drawString(mc.font,line,x+6,row,0xFFF1E2BF,false);
            row+=mc.font.lineHeight;
        }
    }
}
