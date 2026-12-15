package cn.kycraft.lattice.testkit.internal.multiplayer;

import cn.kycraft.lattice.testkit.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import java.util.*;

/** Client actions use vanilla gameMode/input; samples only read this client's ClientLevel. */
final class ClientPlayerBackend implements FacadeGameBackend {
    private final Minecraft client;
    private final ParticipantId source;
    private boolean sneak,sprint,jumpOnce,repeatedJump;
    private Vec3 direction;
    ClientPlayerBackend(Minecraft client,ParticipantId source){this.client=client;this.source=source;}
    private static net.minecraft.core.BlockPos pos(BlockPos p){return new net.minecraft.core.BlockPos(p.x(),p.y(),p.z());}
    private static Vec3 vector(net.minecraft.world.phys.Vec3 p){return new Vec3(p.x,p.y,p.z);}
    @Override public Object playerAction(ParticipantId target,String operation,Object[] args){
        if(!source.equals(target))throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: remote player control");
        if(client.player==null||client.level==null||client.gameMode==null)throw new IllegalStateException("CLIENT_PLAYER_NOT_READY");
        var player=client.player;
        return switch(operation){
            case "useItemOn" -> {var p=(BlockPos)args[0];yield client.gameMode.useItemOn(player,InteractionHand.MAIN_HAND,new BlockHitResult(new net.minecraft.world.phys.Vec3(p.x()+0.5,p.y()+1.0,p.z()+0.5),Direction.UP,pos(p),false)).toString();}
            case "useItem" -> client.gameMode.useItem(player,InteractionHand.MAIN_HAND).toString();
            case "selectSlot" -> {int index=(int)args[0];if(index<0||index>8)throw new IllegalArgumentException("HOTBAR_SLOT_0_TO_8");player.getInventory().selected=index;yield null;}
            case "sneak" -> {sneak=(boolean)args[0];client.options.keyShift.setDown(sneak);yield null;}
            case "sprint" -> {sprint=(boolean)args[0];client.options.keySprint.setDown(sprint);yield null;}
            case "jump" -> {jumpOnce=true;client.options.keyJump.setDown(true);yield null;}
            case "jumpRepeatedly" -> {repeatedJump=(boolean)args[0];client.options.keyJump.setDown(repeatedJump);yield null;}
            case "moveToward" -> {direction=(Vec3)args[0];if(direction.x()==0&&direction.y()==0&&direction.z()==0)throw new IllegalArgumentException("NONZERO_DIRECTION_REQUIRED");yield null;}
            case "stopMoving" -> {direction=null;releaseMovement();yield null;}
            case "lookAt" -> {var p=(BlockPos)args[0];var delta=new net.minecraft.world.phys.Vec3(p.x()+0.5,p.y()+0.5,p.z()+0.5).subtract(player.getEyePosition());player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,Math.sqrt(delta.x*delta.x+delta.z*delta.z))));yield null;}
            case "attack","interactEntity" -> {var ref=(EntityRef)args[0];net.minecraft.world.entity.Entity entity=null;for(var candidate:client.level.entitiesForRendering())if(candidate.getUUID().equals(ref.uuid())){entity=candidate;break;}if(entity==null||entity.isRemoved()||!BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals(ref.typeId()))throw new IllegalStateException("TARGET_NOT_RESOLVED");if(operation.equals("attack")){client.gameMode.attack(player,entity);yield null;}yield client.gameMode.interact(player,entity,InteractionHand.MAIN_HAND).toString();}
            case "breakBlock" -> client.gameMode.startDestroyBlock(pos((BlockPos)args[0]),Direction.UP);
            case "drop" -> player.drop((boolean)args[0]);
            case "selfPos" -> vector(player.position());
            case "selfEyePos" -> vector(player.getEyePosition());
            case "selfRotation" -> new PlayerRotation(player.getYRot(),player.getXRot());
            case "selfSnapshot" -> new PlayerSnapshot(vector(player.position()),vector(player.getEyePosition()),player.getYRot(),player.getXRot());
            default -> throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: client player operation "+operation);
        };
    }
    @Override public void tick(boolean release){
        if(release){sneak=false;sprint=false;jumpOnce=false;repeatedJump=false;direction=null;releaseMovement();}
        if(client.options==null)return;
        client.options.keyShift.setDown(sneak);client.options.keySprint.setDown(sprint);client.options.keyJump.setDown(jumpOnce||repeatedJump);jumpOnce=false;
        if(direction!=null&&client.player!=null){double yaw=Math.toRadians(client.player.getYRot());double f=-Math.sin(yaw)*direction.x()+Math.cos(yaw)*direction.z(),s=Math.cos(yaw)*direction.x()+Math.sin(yaw)*direction.z();client.options.keyUp.setDown(f>0.15);client.options.keyDown.setDown(f< -0.15);client.options.keyLeft.setDown(s>0.15);client.options.keyRight.setDown(s< -0.15);}
    }
    private void releaseMovement(){if(client.options!=null){client.options.keyUp.setDown(false);client.options.keyDown.setDown(false);client.options.keyLeft.setDown(false);client.options.keyRight.setDown(false);}}
    @Override public Optional<ClientBlockSnapshot> block(BlockPos position,long tick){
        if(client.level==null||!client.level.getChunkSource().hasChunk(position.x()>>4,position.z()>>4))return Optional.empty();
        var state=client.level.getBlockState(pos(position));var properties=new TreeMap<String,String>();
        state.getValues().forEach((property,value)->properties.put(property.getName(),propertyValue(property,value)));
        return Optional.of(new ClientBlockSnapshot(position,BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),properties,source,client.level.dimension().location().toString(),tick));
    }
    @SuppressWarnings({"rawtypes","unchecked"}) private static String propertyValue(net.minecraft.world.level.block.state.properties.Property property,Comparable value){return property.getName(value);}
    @Override public Optional<ClientPlayerSnapshot> player(UUID uuid,long tick){
        if(client.level==null)return Optional.empty();
        var player=client.level.getPlayerByUUID(uuid);
        if(!(player instanceof LocalPlayer)&&!(player instanceof RemotePlayer)||player.isRemoved())return Optional.empty();
        var item=player.getMainHandItem();
        return Optional.of(new ClientPlayerSnapshot(uuid,BuiltInRegistries.ENTITY_TYPE.getKey(player.getType()).toString(),vector(player.position()),player.getPose().name(),player.isShiftKeyDown(),player.isSprinting(),BuiltInRegistries.ITEM.getKey(item.getItem()).toString(),item.getCount(),source,client.level.dimension().location().toString(),tick));
    }
}
