package net.vibmc.world;
import net.vibmc.world.gen.vanilla.*;
import org.junit.jupiter.api.Test;
class NetherDbg3Test {
  @Test void dbg() {
    BlendedNoise bn = new BlendedNoise(new LegacyRandomSource(260301L), 0.25, 0.375, 80.0, 60.0, 8.0);
    System.out.println(bn.compute(0,41,0));
    System.out.println(bn.compute(0,42,0));
    System.out.println(bn.compute(8,64,8));
    // manual: main = sampleFbm(main,...) /10+0.5 clamped
    // I can't access internals; but I can reimplement to compare.
  }
}
