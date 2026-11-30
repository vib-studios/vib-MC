package net.vibmc.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EntityRotationParityTest {
    private static final float EPSILON = 0.0001f;

    private static final class TestEntity extends Entity {
        TestEntity() {
            super(null);
        }

        @Override
        public void tick() {
        }
    }

    @Test
    void setRotationWrapsYawAndClampsPitch() {
        TestEntity entity = new TestEntity();

        entity.setRotation(540.0f, 120.0f);
        assertEquals(180.0f, entity.getYaw(), EPSILON);
        assertEquals(90.0f, entity.getPitch(), EPSILON);

        entity.setRotation(-400.0f, -120.0f);
        assertEquals(-40.0f, entity.getYaw(), EPSILON);
        assertEquals(-90.0f, entity.getPitch(), EPSILON);

        entity.setRotation(181.0f, 0.0f);
        assertEquals(-179.0f, entity.getYaw(), EPSILON);
    }

    @Test
    void setPositionAndRotationUsesTheSameNormalization() {
        TestEntity entity = new TestEntity();

        entity.setPositionAndRotation(1.5, 64.0, -2.5, 725.0f, 200.0f);

        assertEquals(1.5, entity.getX());
        assertEquals(64.0, entity.getY());
        assertEquals(-2.5, entity.getZ());
        assertEquals(5.0f, entity.getYaw(), EPSILON);
        assertEquals(90.0f, entity.getPitch(), EPSILON);
    }

    @Test
    void nonFiniteRotationIsStillRejected() {
        TestEntity entity = new TestEntity();

        assertThrows(IllegalArgumentException.class, () -> entity.setRotation(Float.NaN, 0.0f));
        assertThrows(IllegalArgumentException.class, () -> entity.setRotation(0.0f, Float.POSITIVE_INFINITY));
    }
}
