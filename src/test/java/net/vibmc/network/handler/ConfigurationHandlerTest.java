package net.vibmc.network.handler;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.ProtocolState;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationHandlerTest {

    @Test
    void completeRequiresRegistriesSentAndNoPendingKnownPacks() throws Exception {
        ConfigurationHandler handler = new ConfigurationHandler("Player", UUID.randomUUID());
        setBoolean(handler, "sent", true);
        setBoolean(handler, "waitingForKnownPacks", false);
        setBoolean(handler, "registriesSent", false);
        setBoolean(handler, "completed", false);

        ServerPlayer connection = allocate(ServerPlayer.class);
        setDeclaredField(ServerPlayer.class, "protocolState", connection, ProtocolState.CONFIGURATION);

        handler.complete(connection);

        assertFalse(getBoolean(handler, "completed"), "complete must not finish before registries are sent");
        assertEquals(ProtocolState.CONFIGURATION, connection.protocolState(),
                "protocol state must remain CONFIGURATION when completion is rejected");
    }

    @Test
    void completeRejectsWhileWaitingForKnownPacks() throws Exception {
        ConfigurationHandler handler = new ConfigurationHandler("Player", UUID.randomUUID());
        setBoolean(handler, "sent", true);
        setBoolean(handler, "waitingForKnownPacks", true);
        setBoolean(handler, "registriesSent", false);
        setBoolean(handler, "completed", false);

        ServerPlayer connection = allocate(ServerPlayer.class);
        setDeclaredField(ServerPlayer.class, "protocolState", connection, ProtocolState.CONFIGURATION);

        handler.complete(connection);

        assertFalse(getBoolean(handler, "completed"), "complete must not finish while waiting for known packs");
        assertEquals(ProtocolState.CONFIGURATION, connection.protocolState());
    }

    @Test
    void knownPacksSelectedRejectsOutsideConfiguration() throws Exception {
        ConfigurationHandler handler = new ConfigurationHandler("Player", UUID.randomUUID());
        setBoolean(handler, "sent", true);
        setBoolean(handler, "waitingForKnownPacks", true);
        setBoolean(handler, "registriesSent", false);
        setBoolean(handler, "completed", false);

        ServerPlayer connection = allocate(ServerPlayer.class);
        setDeclaredField(ServerPlayer.class, "protocolState", connection, ProtocolState.PLAY);

        handler.knownPacksSelected(connection);

        assertTrue(getBoolean(handler, "waitingForKnownPacks"),
                "late/duplicate known-packs ack outside configuration must not consume the pending sync");
        assertFalse(getBoolean(handler, "registriesSent"),
                "registries must not be sent after leaving configuration");
    }

    private static void setBoolean(Object target, String field, boolean value) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.setBoolean(target, value);
    }

    private static boolean getBoolean(Object target, String field) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.getBoolean(target);
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Constructor<?> objCtor = Object.class.getDeclaredConstructor();
        Method rfGet = Class.forName("sun.reflect.ReflectionFactory").getMethod("getReflectionFactory");
        Object rf = rfGet.invoke(null);
        Method newCtor = rf.getClass().getMethod("newConstructorForSerialization", Class.class, Constructor.class);
        @SuppressWarnings("unchecked")
        Constructor<T> ctor = (Constructor<T>) newCtor.invoke(rf, type, objCtor);
        ctor.setAccessible(true);
        return ctor.newInstance();
    }

    private static void setDeclaredField(Class<?> type, String name, Object target, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
