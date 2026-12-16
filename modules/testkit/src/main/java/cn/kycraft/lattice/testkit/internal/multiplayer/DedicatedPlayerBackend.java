package cn.kycraft.lattice.testkit.internal.multiplayer;

import cn.kycraft.lattice.testkit.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import java.util.*;

/** Dedicated-side TestPlayer adapter: authority/preparation, never client observation. */
final class DedicatedPlayerBackend implements FacadeGameBackend {
    private final MinecraftServer server;
    private final MultiplayerRuntime runtime;
    private final Map<ParticipantId,Teleport> teleports=new HashMap<>();
    private final Set<ParticipantId> sneaking=new HashSet<>(),sprinting=new HashSet<>(),jumping=new HashSet<>();
    private record Teleport(Vec3 position){}
    DedicatedPlayerBackend(MinecraftServer server,MultiplayerRuntime runtime){this.server=server;this.runtime=runtime;}
    private ServerPlayer player(ParticipantId id){var player=server.getPlayerList().getPlayer(runtime.playerUuid(id));if(player==null)throw new IllegalStateException("PLAYER_DISCONNECTED: "+id);return player;}
    private static net.minecraft.core.BlockPos pos(BlockPos p){return new net.minecraft.core.BlockPos(p.x(),p.y(),p.z());}
    private static Vec3 vector(net.minecraft.world.phys.Vec3 p){return new Vec3(p.x,p.y,p.z);}
    private static Object field(Object target,String name){try{var field=ServerGamePacketListenerImpl.class.getDeclaredField(name);field.setAccessible(true);return field.get(target);}catch(ReflectiveOperationException e){throw new IllegalStateException("TELEPORT_ACK_UNOBSERVABLE",e);}}
    @Override public Object playerAction(ParticipantId target,String operation,Object[] args){
        var player=player(target);
        return switch(operation){
            case "teleport" -> {var p=(Vec3)args[0];if(!Double.isFinite(p.x())||!Double.isFinite(p.y())||!Double.isFinite(p.z()))throw new IllegalArgumentException("FINITE_POSITION_REQUIRED");player.teleportTo(p.x(),p.y(),p.z());teleports.put(target,new Teleport(p));yield vector(player.position());}
            case "getItem" -> {var id=(ItemId)args[0];int count=(int)args[1];var key=ResourceLocation.tryParse(id.value());if(key==null||!BuiltInRegistries.ITEM.containsKey(key))throw new IllegalArgumentException("UNKNOWN_ITEM: "+id.value());var item=BuiltInRegistries.ITEM.get(key);if(count<1||count>item.getDefaultMaxStackSize())throw new IllegalArgumentException("ITEM_COUNT_OUT_OF_RANGE");int slot=-1;for(int i=0;i<9;i++)if(player.getInventory().getItem(i).isEmpty()){slot=i;break;}if(slot<0)throw new IllegalStateException("HOTBAR_FULL");player.getInventory().setItem(slot,new ItemStack(item,count));player.getInventory().setChanged();player.containerMenu.broadcastChanges();yield slot;}
            case "selectSlot" -> {int slot=(int)args[0];if(slot<0||slot>8)throw new IllegalArgumentException("HOTBAR_SLOT_0_TO_8");player.getInventory().selected=slot;player.connection.send(new ClientboundSetCarriedItemPacket(slot));yield null;}
            case "useItemOn" -> {var p=(BlockPos)args[0];var block=pos(p);if(!player.canInteractWithBlock(block,1.0)||!player.serverLevel().mayInteract(player,block))throw new IllegalStateException("BLOCK_INTERACTION_DENIED");var hit=new BlockHitResult(new net.minecraft.world.phys.Vec3(p.x()+0.5,p.y()+1.0,p.z()+0.5),Direction.UP,block,false);yield player.gameMode.useItemOn(player,player.serverLevel(),player.getMainHandItem(),InteractionHand.MAIN_HAND,hit).toString();}
            case "useItem" -> player.gameMode.useItem(player,player.serverLevel(),player.getMainHandItem(),InteractionHand.MAIN_HAND).toString();
            case "attack","interactEntity" -> {var reference=(EntityRef)args[0];var entity=player.serverLevel().getEntity(reference.uuid());if(entity==null||entity.isRemoved()||!BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals(reference.typeId()))throw new IllegalStateException("TARGET_NOT_RESOLVED");if(entity==player||!player.canInteractWithEntity(entity.getBoundingBox(),1.0)||!player.serverLevel().getWorldBorder().isWithinBounds(entity.blockPosition()))throw new IllegalStateException("TARGET_OUT_OF_REACH");if(operation.equals("attack")){player.attack(entity);yield null;}yield player.interactOn(entity,InteractionHand.MAIN_HAND).toString();}
            case "breakBlock" -> {var p=pos((BlockPos)args[0]);if(!player.canInteractWithBlock(p,1.0)||!player.serverLevel().mayInteract(player,p))throw new IllegalStateException("BLOCK_BREAK_DENIED");yield player.gameMode.destroyBlock(p);}
            case "lookAt" -> {var p=(BlockPos)args[0];player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,new net.minecraft.world.phys.Vec3(p.x()+0.5,p.y()+0.5,p.z()+0.5));yield null;}
            case "sneak" -> {boolean enabled=(boolean)args[0];player.setShiftKeyDown(enabled);if(enabled)sneaking.add(target);else sneaking.remove(target);yield null;}
            case "sprint" -> {boolean enabled=(boolean)args[0];player.setSprinting(enabled);if(enabled)sprinting.add(target);else sprinting.remove(target);yield null;}
            case "jump" -> {player.jumpFromGround();yield null;}
            case "jumpRepeatedly" -> {if((boolean)args[0])jumping.add(target);else jumping.remove(target);yield null;}
            case "stopMoving" -> {player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);yield null;}
            case "drop" -> player.drop((boolean)args[0]);
            case "selfPos" -> vector(player.position());
            case "selfEyePos" -> vector(player.getEyePosition());
            case "selfRotation" -> new PlayerRotation(player.getYRot(),player.getXRot());
            case "selfSnapshot" -> new PlayerSnapshot(vector(player.position()),vector(player.getEyePosition()),player.getYRot(),player.getXRot());
            default -> throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: server player operation "+operation);
        };
    }
    @Override public boolean actionComplete(ParticipantId target,String operation){
        if(!operation.equals("teleport"))return true;
        var player=player(target);var expected=teleports.get(target);
        if(expected==null)throw new IllegalStateException("NO_PENDING_TELEPORT: "+target);
        var wanted=new net.minecraft.world.phys.Vec3(expected.position().x(),expected.position().y(),expected.position().z());
        Object pending=field(player.connection,"awaitingPositionFromClient");
        if(pending instanceof net.minecraft.world.phys.Vec3 awaiting){
            // Vanilla resends a position packet (new id) when a stale movement packet trips
            // "moved too quickly"; the pending position stays our target, so wait for its ACK.
            if(awaiting.distanceTo(wanted)>0.01)throw new IllegalStateException("TELEPORT_SUPERSEDED: "+target);
            return false;
        }
        if(player.position().distanceTo(wanted)>0.05)return false;
        teleports.remove(target);return true;
    }
    @Override public void tick(boolean release){
        if(release){for(var id:sneaking)player(id).setShiftKeyDown(false);for(var id:sprinting)player(id).setSprinting(false);sneaking.clear();sprinting.clear();jumping.clear();}
        else for(var id:jumping){var player=player(id);if(player.onGround())player.jumpFromGround();}
    }
}
