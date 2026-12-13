import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

// Shared operand generators: corner patterns that stress carries and
// column heights (all-ones, MSB-only, alternating bits, powers of two).
object TestPatterns {
  def mask(width: Int): BigInt = (BigInt(1) << width) - 1

  def corners(width: Int): Seq[BigInt] = {
    val m = mask(width)
    val msb = BigInt(1) << (width - 1)
    val altA = (0 until width).filter(_ % 2 == 1).map(BigInt(1) << _).sum // 0xAAAA...
    val alt5 = (0 until width).filter(_ % 2 == 0).map(BigInt(1) << _).sum // 0x5555...
    Seq(BigInt(0), BigInt(1), BigInt(2), m, m - 1, msb, msb - 1, msb + 1,
        altA, alt5).distinct
  }

  def powersOfTwo(width: Int): Seq[BigInt] =
    (0 until width).map(BigInt(1) << _)
}

class DaddaTreeMultiplierTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "DaddaTreeMultiplier"

  // Exhaustive at small widths: every operand pair, so every partial-
  // product column pattern and compressor combination is exercised.
  for (width <- Seq(2, 4, 6)) {
    it should s"multiply exhaustively at $width bits" in {
      test(new DaddaTreeMultiplier(width)) { dut =>
        val n = 1 << width
        for (a <- 0 until n; b <- 0 until n) {
          dut.io.a.poke(a.U)
          dut.io.b.poke(b.U)
          dut.io.product.expect((a * b).U)
        }
      }
    }
  }

  // Randomized at larger and non-power-of-two widths, which change the
  // Dadda height sequence and column profile.
  for (width <- Seq(8, 12, 16, 24, 32)) {
    it should s"match a * b on randomized $width-bit operands" in {
      test(new DaddaTreeMultiplier(width)) { dut =>
        val rng = new scala.util.Random(1000 + width)
        for (_ <- 0 until 200) {
          val a = BigInt(width, rng)
          val b = BigInt(width, rng)
          dut.io.a.poke(a.U)
          dut.io.b.poke(b.U)
          dut.io.product.expect((a * b).U)
        }
      }
    }

    it should s"match a * b on $width-bit corner patterns" in {
      test(new DaddaTreeMultiplier(width)) { dut =>
        val cs = TestPatterns.corners(width)
        for (a <- cs; b <- cs) {
          dut.io.a.poke(a.U)
          dut.io.b.poke(b.U)
          dut.io.product.expect((a * b).U)
        }
        // Each power of two against max and against itself: isolates
        // single partial-product columns and carry propagation paths.
        val m = TestPatterns.mask(width)
        for (p <- TestPatterns.powersOfTwo(width); b <- Seq(m, p)) {
          dut.io.a.poke(p.U)
          dut.io.b.poke(b.U)
          dut.io.product.expect((p * b).U)
        }
      }
    }
  }
}

class KoggeStoneAdderTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "KoggeStoneAdder"

  def check(dut: KoggeStoneAdder, width: Int, a: BigInt, b: BigInt, cin: Int): Unit = {
    dut.io.a.poke(a.U)
    dut.io.b.poke(b.U)
    dut.io.cin.poke(cin.B)
    val expected = a + b + cin
    dut.io.sum.expect((expected & TestPatterns.mask(width)).U)
    dut.io.cout.expect((expected >> width).B)
  }

  // Exhaustive including carry-in at small widths.
  for (width <- Seq(4, 6)) {
    it should s"add exhaustively at $width bits including carry-in" in {
      test(new KoggeStoneAdder(width)) { dut =>
        val n = 1 << width
        for (a <- 0 until n; b <- 0 until n; cin <- 0 until 2)
          check(dut, width, a, b, cin)
      }
    }
  }

  // Randomized at power-of-two, non-power-of-two, and the 64-bit width
  // the 32-bit multiplier's final adder actually uses (63 kept as an
  // odd-width case).
  for (width <- Seq(5, 8, 12, 16, 31, 32, 63, 64)) {
    it should s"add correctly on randomized $width-bit operands" in {
      test(new KoggeStoneAdder(width)) { dut =>
        val rng = new scala.util.Random(2000 + width)
        for (_ <- 0 until 200) {
          check(dut, width, BigInt(width, rng), BigInt(width, rng), rng.nextInt(2))
        }
      }
    }

    // Carry-propagation stress: all-ones + 1 ripples a carry through
    // every prefix stage; alternating patterns toggle generate/propagate.
    it should s"propagate carries correctly at $width bits" in {
      test(new KoggeStoneAdder(width)) { dut =>
        val m = TestPatterns.mask(width)
        val cs = TestPatterns.corners(width)
        for (a <- cs; b <- cs; cin <- 0 until 2)
          check(dut, width, a, b, cin)
        for (p <- TestPatterns.powersOfTwo(width)) {
          check(dut, width, m, p, 0)
          check(dut, width, p - 1, BigInt(1), 1)
        }
      }
    }
  }
}

class HalfAdderTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "HalfAdder"

  it should "add two bits exhaustively" in {
    test(new HalfAdder) { dut =>
      for (a <- 0 until 2; b <- 0 until 2) {
        dut.io.a.poke(a.B)
        dut.io.b.poke(b.B)
        dut.io.sum.expect((a ^ b).B)
        dut.io.cout.expect((a & b).B)
      }
    }
  }
}
