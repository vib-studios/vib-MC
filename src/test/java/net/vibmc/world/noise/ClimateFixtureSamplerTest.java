package net.vibmc.world.noise;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClimateFixtureSamplerTest {
    @Test
    void sameSeedIsDeterministicAcrossInstancesAndFieldAccess() {
        ClimateFixtureSampler first = new ClimateFixtureSampler(12345L);
        ClimateFixtureSampler second = new ClimateFixtureSampler(12345L);

        for (int x = -129; x <= 129; x += 17) {
            for (int z = -129; z <= 129; z += 17) {
                assertEquals(first.temperature(x, z), second.temperature(x, z));
                assertEquals(first.vegetation(x, z), second.vegetation(x, z));
                assertEquals(first.temperature(x, z), first.temperatureField().compute(x, 0, z));
                assertEquals(first.vegetation(x, z), first.vegetationField().compute(x, 0, z));
            }
        }
    }

    @Test
    void differentSeedsChangeBothFixtureFields() {
        ClimateFixtureSampler first = new ClimateFixtureSampler(1L);
        ClimateFixtureSampler second = new ClimateFixtureSampler(2L);
        int differingTemperature = 0;
        int differingVegetation = 0;

        for (int x = -64; x <= 64; x += 8) {
            for (int z = -64; z <= 64; z += 8) {
                if (Math.abs(first.temperature(x, z) - second.temperature(x, z)) > 1.0e-9) {
                    differingTemperature++;
                }
                if (Math.abs(first.vegetation(x, z) - second.vegetation(x, z)) > 1.0e-9) {
                    differingVegetation++;
                }
            }
        }

        assertTrue(differingTemperature > 0, "temperature fixture should depend on seed");
        assertTrue(differingVegetation > 0, "vegetation fixture should depend on seed");
    }

    @Test
    void fixtureFieldsAreBoundedAndContinuousAcrossCellEdges() {
        ClimateFixtureSampler sampler = new ClimateFixtureSampler(-98765L);
        double largestStep = 0.0;

        for (int coordinate = -70; coordinate <= 70; coordinate++) {
            double temperature = sampler.temperature(coordinate, 3);
            double vegetation = sampler.vegetation(3, coordinate);
            assertTrue(temperature >= -1.0 && temperature <= 1.0, "temperature out of range at " + coordinate);
            assertTrue(vegetation >= -1.0 && vegetation <= 1.0, "vegetation out of range at " + coordinate);

            largestStep = Math.max(largestStep,
                    Math.abs(temperature - sampler.temperature(coordinate + 1, 3)));
            largestStep = Math.max(largestStep,
                    Math.abs(vegetation - sampler.vegetation(3, coordinate + 1)));
        }

        assertTrue(largestStep < 0.1, "adjacent fixture samples should be smooth, largest step " + largestStep);
    }

    @Test
    void fixtureFieldsPlugIntoExistingNoiseRouterScaffold() {
        ClimateFixtureSampler sampler = new ClimateFixtureSampler(4242L);
        DensityFunction constant = DensityFunction.constant(0.0);
        NoiseRouter router = new NoiseRouter(sampler.temperatureField(), sampler.vegetationField(),
                constant, constant, constant, constant, constant, constant, constant, constant, constant);

        assertEquals(sampler.temperature(19, -7), router.temperature().compute(19, 0, -7));
        assertEquals(sampler.vegetation(19, -7), router.vegetation().compute(19, 0, -7));
    }
}
