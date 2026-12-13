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

class DaddaTreeMultiplierRandomTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "DaddaTreeMultiplier (32-bit)"

  it should "match a * b on randomized and corner-case operands" in {
    test(new DaddaTreeMultiplier(width = 32)) { dut =>
      val rng = new scala.util.Random(1234)
      val corners = Seq(
        (BigInt(0), BigInt(0)),
        (BigInt(1), BigInt("4294967295")),
        (BigInt("4294967295"), BigInt("4294967295")),
        (BigInt("2147483648"), BigInt("2147483648")),
        (BigInt("2863311530"), BigInt("1431655765")) // 0xAAAAAAAA * 0x55555555
      )
      val randoms = Seq.fill(200)((BigInt(32, rng), BigInt(32, rng)))
      for ((a, b) <- corners ++ randoms) {
        dut.io.a.poke(a.U)
        dut.io.b.poke(b.U)
        dut.io.product.expect((a * b).U)
      }
    }
  }
}
