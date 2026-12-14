package vn.rtp;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

public final class Rtp extends JavaPlugin implements Listener {
    private final Map<UUID,Search> active=new ConcurrentHashMap<>();
    private final Map<UUID,Long> cooldowns=new ConcurrentHashMap<>();
    private Semaphore slots;
    private YamlConfiguration messages,sounds;
    private long cooldown;
    private int attempts,timeout;

    private YamlConfiguration load(String name){
        File file=new File(getDataFolder(),name);
        if(!file.exists()) saveResource(name,false);
        return YamlConfiguration.loadConfiguration(file);
    }
    @Override public void onEnable(){
        saveDefaultConfig();
        if(!getConfig().contains("nether.radius-version",true)) {
            if(getConfig().getInt("nether.radius",6000)==22000) getConfig().set("nether.radius",6000);
            getConfig().set("nether.radius-version",2);
            saveConfig();
        }
        messages=load("messages.yml");sounds=load("sounds.yml");
        cooldown=TimeUnit.SECONDS.toNanos(Math.max(0,getConfig().getInt("cooldown-seconds",30)));
        slots=new Semaphore(Math.clamp(getConfig().getInt("max-concurrent-searches",4),1,64));
        attempts=Math.clamp(getConfig().getInt("max-chunks",16),1,128);
        timeout=Math.clamp(getConfig().getInt("search-timeout-seconds",30),5,180);
        Bukkit.getPluginManager().registerEvents(this,this);
        Bukkit.getAsyncScheduler().runAtFixedRate(this,t->cooldowns.values().removeIf(end->end-System.nanoTime()<=0),1,1,TimeUnit.MINUTES);
    }
    @Override public void onDisable(){active.clear();cooldowns.clear();}
    @EventHandler public void quit(PlayerQuitEvent event){
        Search s=active.get(event.getPlayer().getUniqueId());
        if(s!=null) s.stopSearch(null);
    }
    private void tell(CommandSender sender,String key,long seconds){
        var msg=LegacyComponentSerializer.legacyAmpersand().deserialize(messages.getString(key,"&cLỗi cấu hình.").replace("<seconds>",Long.toString(seconds)));
        sender.sendMessage(msg);
        if(sender instanceof Player p){
            p.sendActionBar(msg);
            String sound=key.equals("success")?"entity.enderman.teleport":sounds.getString(key,"");
            if(key.equals("search") && sound.equals("ui.button.click")) return;
            if(!sound.isBlank()) p.playSound(p.getLocation(),sound,0.6f,1f);
        }
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(!(sender instanceof Player p)){tell(sender,"player",0);return true;}
        String mode=args.length==0?"overworld":args[0].toLowerCase(Locale.ROOT);
        if(args.length>1 || !MODES.contains(mode)){tell(p,"usage",0);return true;}
        UUID id=p.getUniqueId();
        if(active.containsKey(id)){tell(p,"busy",0);return true;}
        Long end=cooldowns.get(id);
        long left=end==null?0:Bounds.secondsLeft(end-System.nanoTime());
        if(left>0 && !p.hasPermission("rtp.cooldown.bypass")){tell(p,"cooldown",left);return true;}
        boolean normal=mode.equals("overworld");
        boolean nether=mode.equals("nether");
        var expected=normal?World.Environment.NORMAL:nether?World.Environment.NETHER:World.Environment.THE_END;
        String name=normal?getConfig().getString("world","world"):getConfig().getString(mode+".world",nether?"world_nether":"world_the_end");
        World world=Bukkit.getWorld(name);
        if(world==null || world.getEnvironment()!=expected){tell(p,"world",0);return true;}
        WorldBorder border=world.getWorldBorder();
        var center=border.getCenter();
        int radius=getConfig().getInt(mode+".radius",nether?6000:50000);
        var x=Bounds.within(normal?getConfig().getInt("min-x",-50000):-radius,normal?getConfig().getInt("max-x",50000):radius,center.getX(),border.getSize());
        var z=Bounds.within(normal?getConfig().getInt("min-z",-50000):-radius,normal?getConfig().getInt("max-z",50000):radius,center.getZ(),border.getSize());
        if(!x.valid()||!z.valid()){tell(p,"failed",0);return true;}
        if(!slots.tryAcquire()){tell(p,"full",0);return true;}
        var s=new Search(p,world,x,z);
        if(active.putIfAbsent(id,s)!=null){slots.release();tell(p,"busy",0);return true;}
        tell(p,"search",0);
        Bukkit.getAsyncScheduler().runDelayed(this,t->s.stopSearch("failed"),timeout,TimeUnit.SECONDS);
        s.next();
        return true;
    }
    private static final List<String> MODES=List.of("overworld","nether","end");
    @Override public List<String> onTabComplete(CommandSender s,Command c,String alias,String[] args){
        return args.length==1?MODES.stream().filter(m->m.startsWith(args[0].toLowerCase(Locale.ROOT))).toList():List.of();
    }

    private static boolean ground(Block block){
        Material m=block.getType();
        return m.isOccluding() && block.isSolid() && !block.isLiquid() && !Tag.LEAVES.isTagged(m)
            && m!=Material.MAGMA_BLOCK && m!=Material.POWDER_SNOW && m!=Material.CACTUS
            && m!=Material.TNT && m!=Material.SCAFFOLDING && !m.name().endsWith("_LOG")
            && !m.name().endsWith("_ICE") && m!=Material.ICE && m!=Material.GRAVEL
            && !m.name().endsWith("_CONCRETE_POWDER");
    }
    private static Location safe(World w,int x,int z){
        if(w.getEnvironment()==World.Environment.NETHER){
            int clearance=0;
            for(int y=Math.min(122,w.getMaxHeight()-1);y>=Math.max(33,w.getMinHeight()+1);y--){
                Block block=w.getBlockAt(x,y,z);
                if(block.getType().isAir()){clearance++;continue;}
                if(clearance>=3 && ground(block)) {
                    Location dest=landing(w,x,y,z,1);
                    if(dest!=null) return dest;
                }
                clearance=0;
            }
            return null;
        }
        int y=w.getHighestBlockYAt(x,z,HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if(y<=w.getMinHeight() || y+3>=w.getMaxHeight()) return null;
        return landing(w,x,y,z,w.getEnvironment()==World.Environment.THE_END?2:1);
    }
    private static Location landing(World w,int x,int y,int z,int margin){
        Location dest=new Location(w,x+0.5,y+1,z+0.5);
        if(!w.getWorldBorder().isInside(dest)) return null;
        for(int dx=-margin;dx<=margin;dx++) for(int dz=-margin;dz<=margin;dz++) {
            Block floor=w.getBlockAt(x+dx,y,z+dz);
            if(w.getEnvironment()==World.Environment.THE_END && (floor.getType()!=Material.END_STONE || floor.getRelative(0,-1,0).getType()!=Material.END_STONE)) return null;
            if(!ground(floor)) return null;
            if((floor.getType()==Material.SAND || floor.getType()==Material.RED_SAND) && !floor.getRelative(0,-1,0).isSolid()) return null;
            for(int h=1;h<=3;h++) {
                var mat=floor.getRelative(0,h,0).getType();
                if(!mat.isAir() && mat!=Material.SHORT_GRASS && mat!=Material.TALL_GRASS && mat!=Material.FERN) return null;
            }
        }
        return dest;
    }
    private final class Search {
        final Player player;
        final UUID id;
        final World world;
        final Bounds x,z;
        final AtomicBoolean searching=new AtomicBoolean(true);
        int remaining=attempts;
        Search(Player p,World world,Bounds x,Bounds z){player=p;id=p.getUniqueId();this.world=world;this.x=x;this.z=z;}
        void stopSearch(String reason){if(searching.compareAndSet(true,false)) finish(reason,false);}
        void finish(String reason,boolean success){
            if(success) cooldowns.put(id,System.nanoTime()+cooldown);
            if(!active.remove(id,this)) return;
            slots.release();
            if(reason!=null && isEnabled()) player.getScheduler().run(Rtp.this,t->{
                if(success) player.setFallDistance(0);
                tell(player,reason,0);
            },null);
        }
        void next(){
            if(!searching.get() || !isEnabled()) return;
            if(remaining--<=0){stopSearch("failed");return;}
            int cx=x.pick()>>4,cz=z.pick()>>4;
            int margin=world.getEnvironment()==World.Environment.THE_END?2:1;
            Bounds xs=x.interior(cx,margin),zs=z.interior(cz,margin);
            if(!xs.valid()||!zs.valid()){next();return;}
            try {
                world.getChunkAtAsync(cx,cz,true,false).thenAccept(chunk->{
                    if(!searching.get() || !isEnabled()) return;
                    if(chunk==null){next();return;}
                    Bukkit.getRegionScheduler().run(Rtp.this,world,cx,cz,t->{
                        try {
                            if(!searching.get()) return;
                            if(!world.isChunkLoaded(cx,cz)){next();return;}
                            for(int i=0;i<16;i++) {
                                Location dest=safe(world,xs.pick(),zs.pick());
                                if(dest==null) continue;
                                if(player.getScheduler().run(Rtp.this,task->teleport(dest),()->stopSearch(null))==null) stopSearch(null);
                                return;
                            }
                            next();
                        } catch(RuntimeException e){failed(e);}
                    });
                }).exceptionally(e->{failed(e);return null;});
            } catch(RuntimeException e){failed(e);}
        }
        void failed(Throwable e){
            if(!isEnabled()) return;
            getLogger().log(Level.WARNING,"Lỗi tìm vị trí RTP",e);stopSearch("failed");
        }
        void teleport(Location dest){
            if(!searching.compareAndSet(true,false)) return;
            try {
                if(!player.isOnline() || player.isDead() || player.isInsideVehicle() || !world.getWorldBorder().isInside(dest)) {
                    finish("cancelled",false);return;
                }
                dest.setYaw(player.getLocation().getYaw());
                player.setVelocity(new org.bukkit.util.Vector());
                player.teleportAsync(dest,TeleportCause.PLUGIN).whenComplete((ok,error)->{
                    boolean success=error==null && Boolean.TRUE.equals(ok);
                    finish(success?"success":"cancelled",success);
                });
            } catch(RuntimeException e){finish("cancelled",false);}
        }
    }
}
