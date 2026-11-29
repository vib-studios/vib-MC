package net.vibmc.world;
import net.vibmc.world.gen.vanilla.*;
import org.junit.jupiter.api.Test;
class BedrockDbgTest {
  @Test void dbg() {
    VanillaNetherTerrain t = new VanillaNetherTerrain(260301L);
    System.out.println(t.isBedrockRoof(3,123,0));
    System.out.println(t.isBedrockRoof(3,127,0));
  }
}
