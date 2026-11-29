package net.vibmc.player;

import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import net.vibmc.network.JsonText;
import net.vibmc.plugin.event.ChatEvent;
import net.vibmc.plugin.event.PlayerJoinEvent;
import net.vibmc.plugin.event.PlayerQuitEvent;
import net.vibmc.plugin.PluginManager;
import net.vibmc.server.VibMC;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.World;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.vibmc.player.storage.PlayerData;
import net.vibmc.player.storage.PlayerDataStorage;

public class PlayerManager {
    private final Map<UUID, ServerPlayer> players;
    private final Map<String, ServerPlayer> byName;
    private final PlayerDataStorage playerDataStorage;

    public PlayerManager() {
        this(Paths.get("playerdata"));
    }

    public PlayerManager(Path playerDataDirectory) {
        this.players = new ConcurrentHashMap<>();
        this.byName = new ConcurrentHashMap<>();
        this.playerDataStorage = new PlayerDataStorage(playerDataDirectory);
    }

    public synchronized boolean addPlayer(ServerPlayer player) {
        if (player == null || player.getUuid() == null || player.getUsername() == null) {
            return false;
        }
        String nameKey = player.getUsername().toLowerCase(Locale.ROOT);
        ServerPlayer existingByUuid = players.get(player.getUuid());
        if (existingByUuid != null && existingByUuid != player) {
            return false;
        }
        ServerPlayer existingByName = byName.get(nameKey);
        if (existingByName != null && existingByName != player) {
            return false;
        }
        players.put(player.getUuid(), player);
        byName.put(nameKey, player);
        try {
            VibMC server = VibMC.getInstance();
            if (server != null) {
                PluginManager pluginManager = server.getPluginManager();

                PlayerJoinEvent event = new PlayerJoinEvent(player, player.getUsername() + " joined the game");
                pluginManager.fireEvent(event);

                server.getLogger().info("%s joined the game", player.getUsername());

                server.getLogger().info("Player spawn at %.1f, %.1f, %.1f (chunk %d, %d)", player.getX(), player.getY(), player.getZ(), (int) Math.floor(player.getX()) >> 4, (int) Math.floor(player.getZ()) >> 4);
                synchronized (player) {
                    sendJoinPackets(player);
                    broadcastEquipment(player);
                }
                if (event.getJoinMessage() != null && !event.getJoinMessage().isEmpty()) {
                    broadcastMessage(JsonText.component("§e" + event.getJoinMessage()));
                }
            }
            return true;
        } catch (Throwable failure) {
            rollbackAddPlayer(player);
            throw failure;
        }
    }

    private void rollbackAddPlayer(ServerPlayer player) {
        if (player == null || player.getUuid() == null || player.getUsername() == null) {
            return;
        }
        boolean removed = players.remove(player.getUuid(), player);
        byName.remove(player.getUsername().toLowerCase(Locale.ROOT), player);
        try {
            // Join side effects may have published visibility before failing; clean up best-effort.
            removePlayerVisibility(player);
        } catch (Throwable ignored) {
            // Rollback must stay idempotent and never mask the original join failure.
        }
        if (removed) {
            VibMC server = VibMC.getInstance();
            if (server != null) {
                server.getLogger().warn("Rolled back partial player registration for %s", player.getUsername());
            }
        }
    }

    /**
     * Idempotent rollback for a failed login publish. Only removes this exact player instance
     * from registration maps under the PlayerManager monitor, so concurrent disconnect/login
     * races cannot corrupt active registrations. No player data is saved.
     */
    public synchronized void rollbackFailedPublish(ServerPlayer player) {
        rollbackAddPlayer(player);
    }

    public void removePlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUuid();
        String username = player.getUsername();
        String nameKey = username == null ? null : username.toLowerCase(Locale.ROOT);

        if (uuid != null) {
            for (ServerPlayer viewer : players.values()) {
                if (uuid.equals(viewer.getCameraTargetUuid())) viewer.resetSpectatorCamera(true);
            }
        }
        // Return anything on the cursor or in the crafting grid before the snapshot is taken,
        // otherwise those items are silently destroyed on quit.
        VibMC server = VibMC.getInstance();
        if (player.isInWorld()) {
            try {
                net.vibmc.inventory.WindowService.close(player, false);
            } catch (Throwable t) {
                if (server != null) {
                    server.getLogger().warn("Failed to close window for %s during removal: %s",
                            username, t.getMessage());
                }
            }
        }

        boolean removed;
        synchronized (this) {
            boolean removedByUuid = uuid != null && players.remove(uuid, player);
            boolean removedByValue = !removedByUuid && players.values().remove(player);
            removed = removedByUuid || removedByValue;
            if (nameKey != null && !nameKey.isEmpty()) {
                byName.remove(nameKey, player);
            } else {
                byName.values().remove(player);
            }
        }
        if (!removed) {
            return;
        }

        savePlayer(player);
        removePlayerVisibility(player);

        if (username != null && !username.isEmpty()) {
            PlayerQuitEvent event = new PlayerQuitEvent(player, username + " left the game");
            if (server != null) server.getPluginManager().fireEvent(event);
            if (server != null) server.getLogger().info("%s left the game", username);
            String quitMessage = event.getQuitMessage();
            if (quitMessage != null && !quitMessage.isEmpty()) {
                broadcastMessage(JsonText.component("§e" + quitMessage));
            }
        }
    }

    /** Restores by UUID; unknown worlds safely fall back to the main world. */
    public boolean restorePlayer(ServerPlayer player) {
        try {
            Optional<PlayerData> loaded = playerDataStorage.read(player.getUuid());
            if (!loaded.isPresent()) return false;
            PlayerData data = loaded.get();
            World restoredWorld = VibMC.getInstance().getWorldManager().getWorld(data.worldName);
            if (restoredWorld == null) restoredWorld = VibMC.getInstance().getWorldManager().getMainWorld();
            player.restorePersistentState(data, restoredWorld);
            return true;
        } catch (IOException | RuntimeException error) {
            VibMC.getInstance().getLogger().warn("Could not restore player data for %s: %s",
                    player.getUsername(), error.getMessage());
            return false;
        }
    }

    public boolean savePlayer(ServerPlayer player) {
        if (player == null || player.getUuid() == null || !player.isInWorld()) return false;
        try {
            playerDataStorage.write(player.getUuid(), player.snapshotPersistentState());
            return true;
        } catch (IOException | RuntimeException error) {
            VibMC server = VibMC.getInstance();
            if (server != null) server.getLogger().warn("Could not save player data for %s: %s",
                    player.getUsername(), error.getMessage());
            return false;
        }
    }

    public int saveAllPlayers() {
        int saved = 0;
        for (ServerPlayer player : players.values()) if (savePlayer(player)) saved++;
        return saved;
    }

    public ServerPlayer getPlayer(UUID uuid) {
        return players.get(uuid);
    }

    public ServerPlayer getPlayer(String name) {
        return name == null ? null : byName.get(name.toLowerCase(Locale.ROOT));
    }

    public ServerPlayer getPlayerByEntityId(int entityId){
        for(ServerPlayer player:players.values())if(player.getEntityId()==entityId)return player;
        return null;
    }

    public void handleSpectatorInteraction(ServerPlayer spectator,int entityId){
        if(spectator.getGameModeEnum()!=GameMode.SPECTATOR)return;
        ServerPlayer target=getPlayerByEntityId(entityId);
        if(target!=null&&target.getWorld()==spectator.getWorld())spectator.setSpectatorCamera(target);
    }

    public void handleSpectateTeleport(ServerPlayer spectator,UUID targetUuid){
        if(spectator.getGameModeEnum()!=GameMode.SPECTATOR)return;
        ServerPlayer target=getPlayer(targetUuid);
        if(target!=null&&target.getWorld()==spectator.getWorld())
            spectator.teleport(target.getX(),target.getY(),target.getZ());
    }

    public ServerPlayer getPlayer(User user) {
        for (ServerPlayer player : players.values()) {
            if (player.getUser() == user) {
                return player;
            }
        }
        return null;
    }

    public Collection<ServerPlayer> getOnlinePlayers() {
        return Collections.unmodifiableCollection(players.values());
    }

    public int getOnlineCount() {
        return players.size();
    }

    public void respawnPlayer(ServerPlayer player){
        if(player==null||player.isAlive()||!player.isInWorld())return;
        synchronized(player){
            net.vibmc.inventory.WindowService.close(player, false);
            for(ServerPlayer viewer:players.values()){
                if(player.getUuid().equals(viewer.getCameraTargetUuid()))viewer.resetSpectatorCamera(true);
            }
            player.resetSpectatorCamera(false);
            World previous = player.getWorld();
            World destination = previous.environment() == net.vibmc.world.WorldEnvironment.END
                    ? VibMC.getInstance().getWorldManager().getMainWorld()
                    : previous;
            if (destination == null) destination = previous;
            boolean changedWorld = destination != previous;
            if (changedWorld) {
                for (ServerPlayer online : players.values()) {
                    if (online == player) continue;
                    if (online.getWorld() == previous) {
                        sendDestroyEntity(online.getUser(), player.getEntityId());
                        sendDestroyEntity(player.getUser(), online.getEntityId());
                    }
                }
                previous.removeEntity(player);
                player.setWorld(destination);
                player.getUser().setDimensionType(dimension(player));
                destination.addEntity(player);
            }
            player.respawn();
            player.resetChunkStreaming();
            sendRespawn(player.getUser(),player);
            player.teleport(player.getX(),player.getY(),player.getZ());
            sendPlayerAbilities(player.getUser(),player);
            sendHeldItemChange(player.getUser(),player);
            sendUpdateHealth(player.getUser(),player);
            player.sendInventory();
            sendStartWaitingForChunks(player.getUser());
            sendOpLevel(player.getUser(), player);
            sendInitialChunks(player);
            if (!changedWorld) {
                for (ServerPlayer online : players.values()) {
                    if (online == player) continue;
                    if (online.getWorld() == player.getWorld()) {
                        sendDestroyEntity(online.getUser(), player.getEntityId());
                        sendDestroyEntity(player.getUser(), online.getEntityId());
                    }
                }
            }
            synchronizePlayerVisibility(player);
            sendWeather(player.getUser(),player.getWorld().weatherSystem().weather());
            sendWorldInfo(player.getUser(), player);
        }
    }

    public void transferPlayer(ServerPlayer player, World destination) {
        transferPlayer(player, destination, Double.NaN, Double.NaN, Double.NaN);
    }

    /**
     * Moves a player to another world. If target coordinates are finite, the player lands there
     * instead of the destination's default spawn point.
     */
    public void transferPlayer(ServerPlayer player, World destination, double targetX, double targetY, double targetZ) {
        synchronized (player) {
            if (destination == null || destination == player.getWorld()) return;
            net.vibmc.inventory.WindowService.close(player, false);
            for(ServerPlayer viewer:players.values()){
                if(player.getUuid().equals(viewer.getCameraTargetUuid()))viewer.resetSpectatorCamera(true);
            }
            player.resetSpectatorCamera(false);
            World previous = player.getWorld();
            for (ServerPlayer online : players.values()) {
                if (online == player) continue;
                if (online.getWorld() == previous) {
                    sendDestroyEntity(online.getUser(), player.getEntityId());
                    sendDestroyEntity(player.getUser(), online.getEntityId());
                }
            }
            VibMC.getInstance().getLogger().info("Moving %s from %s (%d) to %s (%d)",
                    player.getUsername(), previous.name(), previous.environment().ordinal(),
                    destination.name(), destination.environment().ordinal());
            previous.removeEntity(player);
            player.setWorld(destination);
            player.getUser().setDimensionType(dimension(player));
            destination.addEntity(player);
            player.resetChunkStreaming();
    
            sendRespawn(player.getUser(), player);
            double spawnX;
            double spawnY;
            double spawnZ;
            if (Double.isFinite(targetX) && Double.isFinite(targetY) && Double.isFinite(targetZ)) {
                spawnX = targetX;
                spawnY = targetY;
                spawnZ = targetZ;
            } else {
                if (destination.environment() == net.vibmc.world.WorldEnvironment.END) {
                    int[] platform = destination.ensureEndSpawnPlatform();
                    spawnX = platform[0] + 0.5;
                    spawnY = platform[1];
                    spawnZ = platform[2] + 0.5;
                } else {
                    int baseX = destination.environment() == net.vibmc.world.WorldEnvironment.NETHER ? 8 : 10;
                    int baseZ = 8;
                    spawnX = baseX + 0.5;
                    spawnY = destination.findSafeSpawnY(baseX, baseZ);
                    spawnZ = baseZ + 0.5;
                }
            }
            player.teleport(spawnX, spawnY, spawnZ);
            // Respawn clears client-side inventory/selected slot/abilities even though the
            // authoritative ServerPlayer data survives the dimension transfer.
            sendPlayerAbilities(player.getUser(),player);
            sendHeldItemChange(player.getUser(),player);
            sendUpdateHealth(player.getUser(),player);
            player.sendInventory();
            sendStartWaitingForChunks(player.getUser());
            sendOpLevel(player.getUser(), player);
            sendInitialChunks(player);
            synchronizePlayerVisibility(player);
            sendWeather(player.getUser(), destination.weatherSystem().weather());
            sendWorldInfo(player.getUser(), player);
        }
        }

    private void sendRespawn(User user, ServerPlayer player) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRespawn(dimension(player),player.getWorld().name(),difficulty(),0L,mode(player),mode(player),false,false,false,null,null,null));
    }

    private void synchronizePlayerVisibility(ServerPlayer joining) {
        // A player-list entry must arrive before Spawn Player or vanilla ignores the skin/entity.
        sendPlayerInfoAdd(joining.getUser(), joining);
        for (ServerPlayer online : players.values()) {
            if (online == joining) {
                continue;
            }
            sendPlayerInfoAdd(joining.getUser(), online);
            sendPlayerInfoAdd(online.getUser(), joining);
            if (online.getWorld() == joining.getWorld()) {
                // Idempotent resync: clear any stale client-side copies before spawning.
                sendDestroyEntity(joining.getUser(), online.getEntityId());
                sendDestroyEntity(online.getUser(), joining.getEntityId());
                if (online.getGameModeEnum() != GameMode.SPECTATOR || joining.getGameModeEnum() == GameMode.SPECTATOR)
                    sendSpawnPlayer(joining.getUser(), online);
                if (joining.getGameModeEnum() != GameMode.SPECTATOR || online.getGameModeEnum() == GameMode.SPECTATOR)
                    sendSpawnPlayer(online.getUser(), joining);
            }
        }
    }

    public void removePlayerVisibility(ServerPlayer leaving) {
        if (leaving == null) {
            return;
        }
        UUID uuid = leaving.getUuid();
        for (ServerPlayer online : players.values()) {
            if (online == leaving) {
                continue;
            }
            try {
                if (online.getWorld() == leaving.getWorld()) {
                    sendDestroyEntity(online.getUser(), leaving.getEntityId());
                }
            } catch (Throwable ignored) {
                // Best-effort visibility cleanup during rollback/disconnect.
            }
            if (uuid != null) {
                try {
                    sendPlayerInfoRemove(online.getUser(), uuid);
                } catch (Throwable ignored) {
                    // Best-effort visibility cleanup during rollback/disconnect.
                }
            }
        }
    }

    public void updateGameModeVisibility(ServerPlayer changed) {
        for (ServerPlayer viewer : players.values()) {
            sendPlayerGameMode(viewer.getUser(), changed);
            if (viewer == changed || viewer.getWorld() != changed.getWorld()) continue;
            if (changed.getGameModeEnum() == GameMode.SPECTATOR && viewer.getGameModeEnum() != GameMode.SPECTATOR) {
                sendDestroyEntity(viewer.getUser(), changed.getEntityId());
            } else {
                sendSpawnPlayer(viewer.getUser(), changed);
            }
        }
    }

    private void sendPlayerGameMode(User user, ServerPlayer player) {
        if(user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_19_3)){
            com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.PlayerInfo info=
                    new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.PlayerInfo(
                            profile(player),true,0,mode(player),null,null);
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate(
                    com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_GAME_MODE,info));
        }else{
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo(com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.Action.UPDATE_GAME_MODE,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.PlayerData(null,profile(player),mode(player),0)));
        }
    }

    private void sendInvisibleMetadata(User user, ServerPlayer player, boolean invisible) {
        send(user,entityFlagsPacket(player,invisible));
    }

    /**
     * Shared entity-flag byte. Invisibility (spectator) and the on-fire flag live in the same
     * metadata index, so they have to be written together or one silently clears the other.
     */
    private static com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata entityFlagsPacket(ServerPlayer player,boolean invisible){
        int flags=(invisible?0x20:0)|(player.isBurning()?0x01:0);
        return new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata(player.getEntityId(),java.util.Collections.singletonList(new com.github.retrooper.packetevents.protocol.entity.data.EntityData<Byte>(0,com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes.BYTE,(byte)flags)));
    }

    /** Re-sends a player's entity flags to everyone who can see them, including themselves. */
    public void broadcastEntityFlags(ServerPlayer changed){
        boolean invisible=changed.getGameModeEnum()==GameMode.SPECTATOR;
        for(ServerPlayer viewer:players.values()){
            if(viewer.getWorld()!=changed.getWorld())continue;
            send(viewer.getUser(),entityFlagsPacket(changed,invisible));
        }
    }

    /** Held item and worn armour, so other players see equipment rather than a bare skin. */
    public void broadcastEquipment(ServerPlayer changed){
        for(ServerPlayer viewer:players.values()){
            if(viewer==changed||viewer.getWorld()!=changed.getWorld())continue;
            sendEquipment(viewer.getUser(), changed);
        }
    }

    private void sendEquipment(User user, ServerPlayer player) {
        java.util.List<com.github.retrooper.packetevents.protocol.player.Equipment> equipment=new java.util.ArrayList<>();
        equipment.add(new com.github.retrooper.packetevents.protocol.player.Equipment(com.github.retrooper.packetevents.protocol.player.EquipmentSlot.MAIN_HAND,player.getInventory().getSlot(player.getHeldItemSlot())));
        equipment.add(new com.github.retrooper.packetevents.protocol.player.Equipment(com.github.retrooper.packetevents.protocol.player.EquipmentSlot.OFF_HAND,player.getOffhandItem()));
        equipment.add(new com.github.retrooper.packetevents.protocol.player.Equipment(com.github.retrooper.packetevents.protocol.player.EquipmentSlot.HELMET,player.getArmorPiece(net.vibmc.inventory.Armor.HELMET)));
        equipment.add(new com.github.retrooper.packetevents.protocol.player.Equipment(com.github.retrooper.packetevents.protocol.player.EquipmentSlot.CHEST_PLATE,player.getArmorPiece(net.vibmc.inventory.Armor.CHESTPLATE)));
        equipment.add(new com.github.retrooper.packetevents.protocol.player.Equipment(com.github.retrooper.packetevents.protocol.player.EquipmentSlot.LEGGINGS,player.getArmorPiece(net.vibmc.inventory.Armor.LEGGINGS)));
        equipment.add(new com.github.retrooper.packetevents.protocol.player.Equipment(com.github.retrooper.packetevents.protocol.player.EquipmentSlot.BOOTS,player.getArmorPiece(net.vibmc.inventory.Armor.BOOTS)));
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment(player.getEntityId(),equipment));
    }

    /**
     * Sends a freshly built packet to every player within radius of a point. The factory runs
     * per recipient because wrappers are single-use and some carry version-specific ids;
     * returning null from it skips that player.
     */
    public void broadcastNear(net.vibmc.world.World world,double x,double y,double z,double radius,
                              java.util.function.Function<ServerPlayer,com.github.retrooper.packetevents.wrapper.PacketWrapper<?>> factory){
        double limit=radius*radius;
        for(ServerPlayer player:players.values()){
            if(!player.isInWorld()||player.getWorld()!=world)continue;
            double dx=player.getX()-x,dy=player.getY()-y,dz=player.getZ()-z;
            if(dx*dx+dy*dy+dz*dz>limit)continue;
            com.github.retrooper.packetevents.wrapper.PacketWrapper<?> packet=factory.apply(player);
            if(packet!=null)send(player.getUser(),packet);
        }
    }

    /**
     * Melee attack resolution. Mobs are checked first, then players for PvP. Distances are
     * validated against the server's own positions rather than trusting the click.
     */
    public void handleAttack(ServerPlayer attacker,int targetEntityId){
        if(attacker==null||!attacker.isInWorld()||!attacker.isAlive())return;
        if(attacker.getGameModeEnum()==GameMode.SPECTATOR)return;
        net.vibmc.server.VibMC server=net.vibmc.server.VibMC.getInstance();
        if(server!=null&&server.getMobManager().attack(attacker,targetEntityId))return;
        if(server!=null&&!server.getConfig().pvp())return;
        ServerPlayer target=null;
        for(ServerPlayer online:players.values()){
            if(online.getEntityId()==targetEntityId&&online.getWorld()==attacker.getWorld()){target=online;break;}
        }
        if(target==null||target==attacker||!target.isAlive())return;
        if(!VibMC.getInstance().getConfig().pvp())return;
        double dx=target.getX()-attacker.getX(),dy=target.getY()-attacker.getY(),dz=target.getZ()-attacker.getZ();
        double distance=dx*dx+dy*dy+dz*dz;
        if(distance>36.0)return;
        net.vibmc.world.Effects.swing(attacker,
                com.github.retrooper.packetevents.protocol.player.InteractionHand.MAIN_HAND);
        float damage=net.vibmc.inventory.Weapons.attackDamage(attacker.getInventory().getSlot(attacker.getHeldItemSlot()));
        if(!target.hurt(damage,net.vibmc.entity.DamageSource.PLAYER,attacker.getUsername()))return;
        attacker.addExhaustion(0.1f);
        net.vibmc.world.Effects.sound(attacker.getWorld(),target.getX(),target.getY(),target.getZ(),
                com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_PLAYER_ATTACK_STRONG,
                com.github.retrooper.packetevents.protocol.sound.SoundCategory.PLAYER,1.0f,1.0f);
        knockBack(target,dx,dz);
    }

    /** Vanilla-strength horizontal knockback, applied client-side through Entity Velocity. */
    private void knockBack(ServerPlayer target,double dx,double dz){
        double length=Math.sqrt(dx*dx+dz*dz);
        if(length<1.0E-4)return;
        double strength=0.4;
        com.github.retrooper.packetevents.util.Vector3d velocity=new com.github.retrooper.packetevents.util.Vector3d(
                dx/length*strength,0.36,dz/length*strength);
        send(target.getUser(),new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity(
                target.getEntityId(),velocity));
    }

    public void broadcastPlayerPosition(ServerPlayer moving) {
        for (ServerPlayer online : players.values()) {
            if (online != moving && online.getWorld() == moving.getWorld() && online.getUser() != null) {
                sendEntityTeleport(online.getUser(), moving);
                sendEntityHeadLook(online.getUser(), moving);
            }
        }
    }

    private void sendPlayerInfoAdd(User user, ServerPlayer player) {
        if(user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_19_3)){
            com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.PlayerInfo info=
                    new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.PlayerInfo(
                            profile(player),true,0,mode(player),null,null);
            java.util.EnumSet<com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action> actions=
                    java.util.EnumSet.of(
                            com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER,
                            com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_GAME_MODE,
                            com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LISTED,
                            com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LATENCY,
                            com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME);
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate(actions,info));
        }else{
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo(com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.Action.ADD_PLAYER,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.PlayerData(null,profile(player),mode(player),0)));
        }
    }

    void sendPlayerInfoRemove(User user, UUID uuid) {
        if(user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_19_3))
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove(uuid));
        else
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo(com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.Action.REMOVE_PLAYER,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.PlayerData(null,new com.github.retrooper.packetevents.protocol.player.UserProfile(uuid,""),null,0)));
    }

    private void sendSpawnPlayer(User user, ServerPlayer player) {
        if (user.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_20_2)) {
            // Spawn Player was removed in 1.20.2. Modern clients spawn every entity, including
            // players, through Spawn Entity with the PLAYER entity type.
            send(user, new WrapperPlayServerSpawnEntity(player.getEntityId(),
                    Optional.of(player.getUuid()), EntityTypes.PLAYER,
                    new Vector3d(player.getX(), player.getY(), player.getZ()),
                    player.getPitch(), player.getYaw(), player.getYaw(), 0,
                    Optional.of(new Vector3d(0, 0, 0))));
        } else {
            send(user, new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPlayer(
                    player.getEntityId(), player.getUuid(), location(player)));
        }
        sendInvisibleMetadata(user, player, player.getGameModeEnum() == GameMode.SPECTATOR);
        sendEquipment(user, player);
    }

    private void sendEntityTeleport(User user, ServerPlayer player) {
        if (user == null || player == null) return;
        com.github.retrooper.packetevents.wrapper.PacketWrapper<?> packet = absoluteMovePacket(user, player);
        if (packet != null) send(user, packet);
    }

    /**
     * 1.21.2+ clients do not reset their relative-move baseline on the legacy teleport packet.
     * Position sync does, so every absolute teleport has to use the version-appropriate packet.
     */
    private static com.github.retrooper.packetevents.wrapper.PacketWrapper<?> absoluteMovePacket(
            User user, ServerPlayer player) {
        if (user == null || player == null) return null;
        ClientVersion version = user.getClientVersion();
        Vector3d position = new Vector3d(player.getX(), player.getY(), player.getZ());
        if (version.isNewerThanOrEquals(ClientVersion.V_26_3)) {
            return new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync(
                    player.getEntityId(),
                    new com.github.retrooper.packetevents.protocol.vector.positionpath.LinearPositionPath(position),
                    player.getYaw(), player.getPitch(), player.isOnGround());
        }
        if (version.isNewerThanOrEquals(ClientVersion.V_1_21_2)) {
            return new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync(
                    player.getEntityId(),
                    new com.github.retrooper.packetevents.protocol.entity.EntityPositionData(
                            position, Vector3d.zero(), player.getYaw(), player.getPitch()),
                    player.isOnGround());
        }
        return new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport(
                player.getEntityId(), location(player), player.isOnGround());
    }

    private void sendEntityHeadLook(User user, ServerPlayer player) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook(player.getEntityId(),player.getYaw()));
    }

    void sendDestroyEntity(User user, int entityId) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities(entityId));
    }

    public void broadcastBlockChange(World world, int x, int y, int z, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState state) {
        for (ServerPlayer player : players.values()) {
            if (player.getWorld() != world) continue;
            try {
                User user = player.getUser();
                int stateId = net.vibmc.network.packetevents.PacketEventsStateMappings.id(
                        state, user.getClientVersion());
                send(user, new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange(
                        new com.github.retrooper.packetevents.util.Vector3i(x, y, z), stateId));
            } catch (Throwable t) {
                VibMC server = VibMC.getInstance();
                if (server != null) {
                    server.getLogger().warn("Failed to broadcast block change (%d,%d,%d) in %s to %s: %s",
                            x, y, z, world == null ? "unknown" : world.name(), player.getUsername(), t.getMessage());
                }
            }
        }
    }

    public void broadcastMessage(String message) {
        for (ServerPlayer player : players.values()) {
            try {
                player.sendMessage(message);
            } catch (Throwable t) {
                VibMC server = VibMC.getInstance();
                if (server != null) {
                    server.getLogger().warn("Failed to broadcast message to %s: %s",
                            player.getUsername(), t.getMessage());
                }
            }
        }
    }

    public void broadcastMessage(String message, ServerPlayer exclude) {
        for (ServerPlayer player : players.values()) {
            if (player != exclude) {
                try {
                    player.sendMessage(message);
                } catch (Throwable t) {
                    VibMC server = VibMC.getInstance();
                    if (server != null) {
                        server.getLogger().warn("Failed to broadcast message to %s: %s",
                                player.getUsername(), t.getMessage());
                    }
                }
            }
        }
    }

    public void handleChat(ServerPlayer sender, String message) {
        if (message.startsWith("/")) {
            VibMC.getInstance().getCommandManager().execute(new CommandSender(sender), message);
            return;
        }

        ChatEvent event = new ChatEvent(sender, message);
        VibMC.getInstance().getPluginManager().fireEvent(event);
        if (event.isCancelled()) return;

        String eventMessage = event.getMessage();
        if (eventMessage == null || eventMessage.isEmpty()) {
            return;
        }
        broadcastMessage(JsonText.component("<" + sender.getUsername() + "> " + eventMessage));
    }

    public void tickAll() {
        for (ServerPlayer player : players.values()) {
            // World.tick() owns entity updates; this pass only manages per-player streaming.
            updateChunkStream(player);
        }
    }

    private void updateChunkStream(ServerPlayer player) {
        if (player.hasChunkStreamingFailed()) return;
        synchronized (player) {
            int cx = (int) Math.floor(player.getX()) >> 4;
            int cz = (int) Math.floor(player.getZ()) >> 4;
            int configuredViewDistance = VibMC.getInstance().getConfig().getViewDistance();
            boolean centerChanged=cx!=player.getLoadedChunkX()||cz!=player.getLoadedChunkZ();
            if (!centerChanged && player.getStreamedViewDistance() >= configuredViewDistance) return;
            if(centerChanged)sendViewPosition(player.getUser(),cx,cz);
            int viewDist = Math.min(configuredViewDistance, player.getStreamedViewDistance());
            Set<Long> wanted = new HashSet<>();
            for (int dx = -viewDist; dx <= viewDist; dx++) {
                for (int dz = -viewDist; dz <= viewDist; dz++) {
                    wanted.add(chunkKey(cx + dx, cz + dz));
                }
            }
            // Fill the newly visible edge before removing the old distant edge. This avoids
            // a one-tick hole/flicker when crossing a chunk boundary.
            for (Long key : wanted) {
                if (player.getSentChunks().add(key)) {
                    sendChunk(player, player.getWorld(), (int) (key >> 32), (int) (key & 0xFFFFFFFFL));
                }
            }
            for (Long key : new ArrayList<>(player.getSentChunks())) {
                if (!wanted.contains(key)) {
                    sendUnloadChunk(player.getUser(), (int) (key >> 32), (int) (key & 0xFFFFFFFFL));
                    player.getSentChunks().remove(key);
                }
            }
            player.setLoadedChunk(cx, cz);
            player.advanceStreamedViewDistance(configuredViewDistance);
        }
        }

    private static long chunkKey(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xffffffffL);
    }

    void sendUnloadChunk(User user, int chunkX, int chunkZ) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUnloadChunk(chunkX,chunkZ));
    }

    void sendViewDistance(User user,int distance){
        if(user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_14))
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateViewDistance(distance));
    }

    void sendViewPosition(User user,int chunkX,int chunkZ){
        if(user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_14))
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateViewPosition(chunkX,chunkZ));
    }

    void sendJoinPackets(ServerPlayer player) {
        User user = player.getUser();
        if (user == null) return;
        World world = player.getWorld();
        // Warm up registry codec cache for this client version (now backed by PE + ViaVersion NBT)
        try {
            if (net.vibmc.registry.RegistryDataCodec.usesSplitRegistries(user.getClientVersion())) {
                net.vibmc.registry.RegistryDataCodec.splitRegistries(user.getClientVersion());
            } else {
                net.vibmc.registry.RegistryDataCodec.create(user.getClientVersion());
            }
        } catch (Exception ignored) {
            // Cache warmup best-effort
        }

        sendLoginPlay(user, player);
        sendRegistryTags(user);
        sendServerBrand(user);
        sendDifficulty(user);
        sendPlayerAbilities(user, player);
        sendHeldItemChange(user, player);
        sendWorldInfo(user, player);
        sendSpawnPosition(user, player);
        sendUpdateHealth(user, player);
        player.sendInventory();
        sendPlayerPosition(user, player);
        sendStartWaitingForChunks(user);
        sendOpLevel(user, player);

        // Chunks first: a spawn packet for a player standing in an unloaded chunk is ignored.
        sendInitialChunks(player);
        synchronizePlayerVisibility(player);
        sendWeather(user, world.weatherSystem().weather());
    }

    void sendInitialChunks(ServerPlayer player) {
        synchronized (player) {
            if (player.getLoadedChunkX() != Integer.MIN_VALUE) return;
            World world = player.getWorld();
            int centerX = (int) Math.floor(player.getX()) >> 4;
            int centerZ = (int) Math.floor(player.getZ()) >> 4;
            int configuredViewDistance=VibMC.getInstance().getConfig().getViewDistance();
            sendViewDistance(player.getUser(),configuredViewDistance);
            sendViewPosition(player.getUser(),centerX,centerZ);
            int viewDistance = Math.min(1, configuredViewDistance);
            for (int radius = 0; radius <= viewDistance; radius++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        int chunkX = centerX + dx;
                        int chunkZ = centerZ + dz;
                        long key=chunkKey(chunkX,chunkZ);
                        // Reserve the key before encoding/sending so concurrent tick streaming
                        // cannot send the same chunk twice during initial join setup.
                        if(player.getSentChunks().add(key))sendChunk(player, world, chunkX, chunkZ);
                    }
                }
            }
            player.setLoadedChunk(centerX, centerZ);
        }
    }

    private void sendRegistryTags(User user) {
        if (user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_13)
                && user.getClientVersion().isOlderThan(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_20_2)) {
            send(user,net.vibmc.network.packetevents.PacketEventsTags.create(user.getClientVersion()));
        }
    }

    private void sendStartWaitingForChunks(User user){
        if(user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_20_3)){
            send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChangeGameState(
                    com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChangeGameState.Reason.START_LOADING_CHUNKS,0.0f));
        }
    }

    private void sendServerBrand(User user) {
        String channel = user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_13)
                ? "minecraft:brand" : "MC|Brand";
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPluginMessage(channel,brandData()));
    }

    private void sendLoginPlay(User user, ServerPlayer player) {
        user.setDimensionType(dimension(player));
        sendJoin(user,player);
    }

    private void sendDifficulty(User user) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDifficulty(difficulty(),false));
    }

    private void sendPlayerAbilities(User user, ServerPlayer player) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerAbilities(player.isInvulnerable(),player.isFlying(),player.isAllowFlight(),player.getGameModeEnum()==GameMode.CREATIVE,.05f,.1f));
    }

    private void sendHeldItemChange(User user, ServerPlayer player) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHeldItemChange(player.getHeldItemSlot()));
    }

    private void sendPlayerPosition(User user, ServerPlayer player) {
        player.teleport(player.getX(),player.getY(),player.getZ());
    }

    public void broadcastWorldTime(World world) {
        for (ServerPlayer player : players.values()) {
            if (player.getWorld() != world) continue;
            try {
                sendWorldInfo(player.getUser(), player);
            } catch (Throwable t) {
                VibMC server = VibMC.getInstance();
                if (server != null) {
                    server.getLogger().warn("Failed to broadcast world time in %s to %s: %s",
                            world == null ? "unknown" : world.name(), player.getUsername(), t.getMessage());
                }
            }
        }
    }

    private void sendWorldInfo(User user, ServerPlayer player) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTimeUpdate(player.getWorld().getWorldTime(),player.getWorld().getDayTime()));
    }

    private void sendSpawnPosition(User user, ServerPlayer player) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPosition(new com.github.retrooper.packetevents.util.Vector3i((int)player.getX(),(int)player.getY(),(int)player.getZ())));
    }

    private void sendUpdateHealth(User user, ServerPlayer player) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateHealth(player.getHealth(),player.getFoodLevel(),player.getFoodSaturation()));
    }

    void sendChunk(ServerPlayer player, World world, int chunkX, int chunkZ) {
        if (player.hasChunkStreamingFailed()) return;
        com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData packet = null;
        try {
            WorldChunk chunk = world.getChunk(chunkX, chunkZ);
            if (chunk != null) {
                packet = net.vibmc.network.packetevents.PacketEventsChunkAdapter.wrap(
                        chunk, player.getUser().getClientVersion());
                send(player.getUser(), packet);
            }
        } catch (RuntimeException error) {
            if (packet != null && packet.buffer != null) {
                com.github.retrooper.packetevents.netty.buffer.ByteBufHelper.release(packet.buffer);
                packet.buffer = null;
            }
            if (player.markChunkStreamingFailed()) {
                VibMC.getInstance().getLogger().warn(
                        "Chunk streaming is unavailable for %s protocol %d: %s",
                        player.getUsername(), player.getUser().getClientVersion().getProtocolVersion(), error);
                player.disconnect("This client version's chunk format is not supported yet.");
            }
        }
    }

    public void broadcastWeather(World world, String weather) {
        for (ServerPlayer player : players.values()) {
            if (player.getWorld() != world) continue;
            try {
                sendWeather(player.getUser(), weather);
            } catch (Throwable t) {
                VibMC server = VibMC.getInstance();
                if (server != null) {
                    server.getLogger().warn("Failed to broadcast weather '%s' in %s to %s: %s",
                            weather, world == null ? "unknown" : world.name(), player.getUsername(), t.getMessage());
                }
            }
        }
    }

    private void sendWeather(User user, String weather) {
        boolean raining = !"clear".equals(weather);
        sendGameState(user, raining ? 2 : 1, 0.0f);
        sendGameState(user, 7, raining ? 1.0f : 0.0f);
        sendGameState(user, 8, "thunder".equals(weather) ? 1.0f : 0.0f);
    }

    private void sendGameState(User user, int reason, float value) {
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChangeGameState(reason,value));
    }

    void sendOpLevel(User user, ServerPlayer player) {
        // F3+F4 gamemode switcher and F3+N spectator toggle require the client op permission level.
        // Vanilla sends EntityStatus with 24+level: 24=0, 25=1, 26=2, 27=3, 28=4.
        int level = 0;
        VibMC server = VibMC.getInstance();
        if (server != null && server.getOperatorManager() != null
                && player != null && player.getUuid() != null
                && server.getOperatorManager().isOperator(player.getUuid())) {
            level = 4;
        }
        send(user, new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityStatus(
                player.getEntityId(), 24 + level));
    }

    public void updateOpLevel(ServerPlayer player) {
        if (player == null || player.getUser() == null) return;
        sendOpLevel(player.getUser(), player);
    }


    private static void send(User user,com.github.retrooper.packetevents.wrapper.PacketWrapper<?> packet){if(user!=null)user.sendPacket(packet);}
    private static com.github.retrooper.packetevents.protocol.world.Location location(ServerPlayer p){return new com.github.retrooper.packetevents.protocol.world.Location(p.getX(),p.getY(),p.getZ(),p.getYaw(),p.getPitch());}
    private static com.github.retrooper.packetevents.protocol.player.GameMode mode(ServerPlayer p){return com.github.retrooper.packetevents.protocol.player.GameMode.getById(p.getGameMode());}
    private static com.github.retrooper.packetevents.protocol.player.UserProfile profile(ServerPlayer p){return p.getUser().getProfile();}
    private static com.github.retrooper.packetevents.protocol.world.Difficulty difficulty(){return com.github.retrooper.packetevents.protocol.world.Difficulty.valueOf(VibMC.getInstance().getConfig().difficulty().toUpperCase(java.util.Locale.ROOT));}
    private static byte[] brandData(){byte[] text="vib-MC".getBytes(java.nio.charset.StandardCharsets.UTF_8);byte[] data=new byte[text.length+1];data[0]=(byte)text.length;System.arraycopy(text,0,data,1,text.length);return data;}
    private static com.github.retrooper.packetevents.protocol.world.dimension.DimensionType dimension(ServerPlayer p){
        com.github.retrooper.packetevents.protocol.player.ClientVersion version = p.getUser().getClientVersion();
        switch(p.getWorld().environment()){
            case NETHER:return com.github.retrooper.packetevents.protocol.world.dimension.DimensionTypes.THE_NETHER;
            case END:
                if (version.isNewerThanOrEquals(com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_21_9)) {
                    return com.github.retrooper.packetevents.protocol.world.dimension.DimensionTypes.THE_END;
                } else {
                    return com.github.retrooper.packetevents.protocol.world.dimension.DimensionTypes.THE_END_PRE_1_21_9;
                }
            // vib-MC intentionally keeps the classic 0..255 build range on modern clients.
            // Use version-appropriate overworld type, but RegistryDataCodec forces min_y=0 height=256.
            default:
                if (version.isNewerThanOrEquals(com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_18)) {
                    return com.github.retrooper.packetevents.protocol.world.dimension.DimensionTypes.OVERWORLD;
                } else {
                    return com.github.retrooper.packetevents.protocol.world.dimension.DimensionTypes.OVERWORLD_PRE_1_18;
                }
        }
    }
    private static void sendJoin(User user,ServerPlayer p){
        com.github.retrooper.packetevents.protocol.nbt.NBTCompound codec = user.getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_20_2)
                ? new com.github.retrooper.packetevents.protocol.nbt.NBTCompound()
                : net.vibmc.registry.RegistryDataCodec.create(user.getClientVersion());
        java.util.List<String> worlds = java.util.Collections.singletonList(p.getWorld().name());
        send(user,new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerJoinGame(
                p.getEntityId(),false,mode(p),null,worlds,codec,dimension(p),difficulty(),
                p.getWorld().name(),0L,VibMC.getInstance().getConfig().getMaxPlayers(),8,8,false,true,false,false,null,null));
    }

}
