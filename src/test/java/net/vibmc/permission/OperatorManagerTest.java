package net.vibmc.permission;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OperatorManagerTest {
    @TempDir Path temporaryDirectory;

    @Test
    void operatorsRoundTripThroughVanillaShapedJson() throws Exception {
        Path path=temporaryDirectory.resolve("ops.json");
        ServerPlayer player=new ServerPlayer(new World(1L,"test"),null,"Operator",UUID.randomUUID());
        OperatorManager manager=new OperatorManager(path);
        manager.add(player);
        assertTrue(manager.isOperator(player.getUuid()));
        assertTrue(new OperatorManager(path).isOperator(player.getUuid()));
        manager.remove(player);
        assertFalse(manager.isOperator(player.getUuid()));
    }

    @Test
    void canBypassPlayerLimitReadsVanillaOpsFlag() throws Exception {
        Path path=temporaryDirectory.resolve("ops.json");
        UUID bypassing=UUID.randomUUID();
        UUID regular=UUID.randomUUID();
        String json="[\n"
                +"  {\"uuid\":\""+bypassing+"\",\"name\":\"Bypass\",\"level\":4,\"bypassesPlayerLimit\":true},\n"
                +"  {\"uuid\":\""+regular+"\",\"name\":\"Regular\",\"level\":4,\"bypassesPlayerLimit\":false}\n"
                +"]\n";
        java.nio.file.Files.write(path, json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        OperatorManager manager=new OperatorManager(path);
        assertTrue(manager.canBypassPlayerLimit(bypassing));
        assertFalse(manager.canBypassPlayerLimit(regular));
        assertFalse(manager.canBypassPlayerLimit(UUID.randomUUID()));
        assertFalse(manager.canBypassPlayerLimit(null));
    }

    @Test
    void reOppingPlayerPreservesConfiguredPlayerLimitBypass() throws Exception {
        Path path=temporaryDirectory.resolve("ops.json");
        UUID uuid=UUID.randomUUID();
        String json="[{\"uuid\":\""+uuid+"\",\"name\":\"Bypass\",\"level\":4,\"bypassesPlayerLimit\":true}]";
        java.nio.file.Files.write(path, json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        OperatorManager manager=new OperatorManager(path);
        assertTrue(manager.canBypassPlayerLimit(uuid));

        ServerPlayer player=new ServerPlayer(new World(1L,"test"),null,"Bypass",uuid);
        manager.add(player);

        assertTrue(manager.isOperator(uuid));
        assertTrue(manager.canBypassPlayerLimit(uuid));
        assertTrue(new OperatorManager(path).canBypassPlayerLimit(uuid),
                "re-op must not clear a configured bypassesPlayerLimit flag");
    }
}
