import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class DaddaTreeMultiplierTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "DaddaTreeMultiplier"

  it should "compute correct multiplication results" in {
    test(new DaddaTreeMultiplier(width = 4)) { dut =>
      // Define test cases
      val testCases = Seq(
        (3, 3, 9),    // 3 * 3 = 9
        (0, 5, 0),    // 0 * 5 = 0
        (7, 8, 56),   // 7 * 8 = 56
        (15, 15, 225) // 15 * 15 = 225
      )

      // Test each case
      for ((x, y, expected) <- testCases) {
        dut.io.a.poke(x.U)
        dut.io.b.poke(y.U)

        // Step the clock to allow computation
        dut.clock.step(1)

        // Print intermediate results (Optional)
        println(s"Inputs: x=$x, y=$y")
        println(s"Expected: $expected, Output: ${dut.io.product.peek().litValue}")

        // Check the result
        dut.io.product.expect(expected.U)
      }
    }
  }
}

class KoggeStoneAdderTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "KoggeStoneAdder"

  it should "add correctly for every 4-bit input combination" in {
    test(new KoggeStoneAdder(width = 4)) { dut =>
      for (a <- 0 until 16; b <- 0 until 16; cin <- 0 until 2) {
        dut.io.a.poke(a.U)
        dut.io.b.poke(b.U)
        dut.io.cin.poke(cin.B)
        val expected = a + b + cin
        dut.io.sum.expect((expected & 0xf).U)
        dut.io.cout.expect((expected >> 4).B)
      }
    }
  }

  it should "add correctly at 63 bits (the multiplier's final-adder width)" in {
    test(new KoggeStoneAdder(width = 63)) { dut =>
      val rng = new scala.util.Random(42)
      val mask = (BigInt(1) << 63) - 1
      for (_ <- 0 until 200) {
        val a = BigInt(63, rng)
        val b = BigInt(63, rng)
        val cin = rng.nextInt(2)
        dut.io.a.poke(a.U)
        dut.io.b.poke(b.U)
        dut.io.cin.poke(cin.B)
        val expected = a + b + cin
        dut.io.sum.expect((expected & mask).U)
        dut.io.cout.expect((expected >> 63).B)
      }
    }
  }
}
