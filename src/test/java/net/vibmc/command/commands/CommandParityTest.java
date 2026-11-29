package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandManager;
import net.vibmc.network.packetevents.PacketEventsRuntime;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandParityTest {
    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        VibMC server = (VibMC) allocateInstance.invoke(unsafe, VibMC.class);
        Field logger = VibMC.class.getDeclaredField("logger");
        logger.setAccessible(true);
        logger.set(server, new Logger("test", false));
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, server);
    }

    @AfterEach
    void restoreServer() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void registersCommonVanillaCommands() {
        CommandManager commands = new CommandManager();

        Command version = commands.getCommand("version");
        Command me = commands.getCommand("me");
        assertNotNull(version);
        assertNotNull(me);
        assertNull(version.getPermission(), "/version should be available to everyone");
        assertNull(me.getPermission(), "/me should be available to everyone");
    }

    @Test
    void versionUsesConfiguredParityRelease() {
        assertTrue(VersionCommand.versionText().contains(
                PacketEventsRuntime.SERVER_VERSION.getReleaseName()));
    }

    @Test
    void meFormatsVanillaEmote() {
        assertEquals("* Player waves", MeCommand.formatMessage("Player", "waves"));
    }
}
