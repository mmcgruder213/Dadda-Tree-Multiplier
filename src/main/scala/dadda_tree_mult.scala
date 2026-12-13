import chisel3._
import chisel3.util._

// A Half Adder Module
class HalfAdder extends Module {
  val io = IO(new Bundle {
    val a = Input(Bool())
    val b = Input(Bool())
    val sum = Output(Bool())
    val cout = Output(Bool())
  })

  io.sum := io.a ^ io.b
  io.cout := io.a & io.b
}

// A Kogge-Stone parallel-prefix adder.
//
// Unlike a ripple-carry adder, where the carry into bit i must wait for every
// lower bit to resolve in sequence (O(width) carry delay), the prefix network
// combines generate/propagate pairs in log2(width) stages. Each stage doubles
// the span over which carries are resolved, so the final addition keeps pace
// with the logarithmic-depth Dadda reduction tree feeding it. The cost is
// more wiring and prefix cells: roughly width * log2(width) combine nodes.
class KoggeStoneAdder(val width: Int) extends Module {
  val io = IO(new Bundle {
    val a   = Input(UInt(width.W))  // First input number
    val b   = Input(UInt(width.W))  // Second input number
    val cin = Input(Bool())         // Initial carry-in
    val sum = Output(UInt(width.W)) // Sum output
    val cout = Output(Bool())       // Final carry-out
  })

  // Per-bit generate (g) and propagate (p) signals.
  // g(i): bit i generates a carry regardless of carry-in.
  // p(i): bit i propagates an incoming carry to the next bit.
  var g = (0 until width).map(i => io.a(i) & io.b(i)).toArray
  var p = (0 until width).map(i => io.a(i) ^ io.b(i)).toArray
  val p0 = p.clone() // original propagates, needed for the final sum XOR

  // Prefix network: at each stage, bit i combines with bit i - offset.
  // After the stage with offset k, g(i)/p(i) describe the whole span
  // [i - 2k + 1, i], so log2(width) stages cover the full width.
  var offset = 1
  while (offset < width) {
    val gNext = g.clone()
    val pNext = p.clone()
    for (i <- offset until width) {
      gNext(i) = g(i) | (p(i) & g(i - offset))
      pNext(i) = p(i) & p(i - offset)
    }
    g = gNext
    p = pNext
    offset *= 2
  }

  // Carry into bit i comes from the prefix span ending at bit i - 1,
  // qualified by the external carry-in.
  val carries = (0 until width).map { i =>
    if (i == 0) io.cin else g(i - 1) | (p(i - 1) & io.cin)
  }
  val sumBits = (0 until width).map(i => p0(i) ^ carries(i))

  io.sum := Cat(sumBits.reverse)
  io.cout := g(width - 1) | (p(width - 1) & io.cin)
}

class DaddaTreeMultiplier(val width: Int) extends Module {
   val io = IO(new Bundle {
    val a   = Input(UInt(width.W))  // First input number
    val b   = Input(UInt(width.W))  // Second input number
    val product = Output(UInt((2 * width).W)) // Product
  })

  // Dadda height sequence: d(1) = 2, d(j+1) = floor(3 * d(j) / 2),
  // giving 2, 3, 4, 6, 9, 13, 19, 28, 42, ...
  // Each reduction stage compresses every column down to the next lower
  // height in this sequence, so the number of stages grows logarithmically
  // with the operand width (8 stages for a 32-bit multiplier).
  def daddaHeights(maxHeight: Int): Seq[Int] = {
    var heights = Seq(2)
    while (heights.last < maxHeight) {
      heights = heights :+ (3 * heights.last / 2)
    }
    heights
  }

  def generatePartialProducts(x: UInt, y: UInt): Seq[Seq[Bool]] = {
    val x_bool = x.asBools
    val y_bool = y.asBools.reverse

    val front = for (j <- 1 to width) yield (x_bool.drop(width - j)).zip(y_bool.take(j)).map({case (x, y) => x & y})
    val back = for (j <- 1 to width-1) yield (x_bool.take(width - j)).zip(y_bool.drop(j)).map({case (x, y) => x & y})

    (front ++ back).reverse
  }

  def fullAdder(a: Bool, b: Bool, cin: Bool): (Bool, Bool) = {
    val sum = a ^ b ^ cin // XOR for the sum
    val carry = (a & b) | (b & cin) | (a & cin) // Carry logic
    (sum, carry)
  }

  def halfAdder(a: Bool, b: Bool): (Bool, Bool) = {
    val sum = a ^ b       // XOR for the sum
    val carry = a & b     // AND for the carry
    (sum, carry)
  }

  // One parallel Dadda reduction stage.
  //
  // Every column is compressed at the same time -- this is the key
  // difference from a serial reduction that applies one adder, feeds the
  // sum back into the same column, and repeats (which unrolls into a chain
  // hundreds of adders deep). Here each column gets exactly enough
  // compressors to bring its height down to `targetHeight`, all operating
  // in parallel, so a stage adds only one full-adder delay.
  //
  // Column i's effective height includes the carries produced by column
  // i-1 in this stage, since those carries land in column i for the next
  // stage. A full adder reduces a column's height by 2 (3 bits in, 1 sum
  // bit stays), a half adder by 1 (2 bits in, 1 sum bit stays), so an
  // excess of `e` bits is removed with e/2 full adders plus one half
  // adder when e is odd. Compressor inputs are taken from the column's
  // own bits first; incoming carries are only consumed directly if the
  // column itself does not have enough bits.
  def daddaStage(columns: Seq[Seq[Bool]], targetHeight: Int): Seq[Seq[Bool]] = {
    var carriesIn: Seq[Bool] = Seq.empty
    val nextColumns = columns.map { column =>
      val excess = math.max(0, column.length + carriesIn.length - targetHeight)
      val numFull = excess / 2
      val numHalf = excess % 2
      val pool = column ++ carriesIn
      val (inputs, leftover) = pool.splitAt(3 * numFull + 2 * numHalf)

      val fullResults = inputs.take(3 * numFull).toList.grouped(3).map {
        case List(a, b, c) => fullAdder(a, b, c)
      }.toSeq
      val halfResults = inputs.drop(3 * numFull).toList.grouped(2).map {
        case List(a, b) => halfAdder(a, b)
      }.toSeq

      val sums = (fullResults ++ halfResults).map(_._1)
      carriesIn = (fullResults ++ halfResults).map(_._2)
      leftover ++ sums
    }
    // Carries out of the most significant column form a new column.
    if (carriesIn.nonEmpty) nextColumns :+ carriesIn else nextColumns
  }

  // Reduce the partial products stage by stage, from the largest Dadda
  // height below the tallest column down to height 2, leaving two rows.
  def reducePartialProducts(partialProducts: Seq[Seq[Bool]]): Seq[Seq[Bool]] = {
    val maxHeight = partialProducts.map(_.length).max
    val targets = daddaHeights(maxHeight).filter(_ < maxHeight).reverse
    targets.foldLeft(partialProducts) { (columns, target) =>
      daddaStage(columns, target)
    }
  }

  def prefixAdd(finalPartials: Seq[Seq[Bool]]): UInt = {
    // Pad every column to height 2 and to the full product width, then
    // collect the two remaining rows bit by bit (column i = weight 2^i).
    val columns = finalPartials.padTo(2 * width, Seq.empty[Bool])
      .map(_.padTo(2, false.B))
    val row0 = Cat(columns.map(_(0)).reverse)
    val row1 = Cat(columns.map(_(1)).reverse)

    val adder = Module(new KoggeStoneAdder(2 * width))
    adder.io.a := row0
    adder.io.b := row1
    adder.io.cin := false.B

    // The product of two width-bit numbers fits in 2*width bits, so the
    // final carry-out is always zero.
    adder.io.sum
  }

  val partials = generatePartialProducts(io.a, io.b)
  val reducedPartials = reducePartialProducts(partials)
  io.product := prefixAdd(reducedPartials)
}

// Generate the Verilog
object DaddaTreeMultiplier extends App {
  println("Starting Verilog generation...")
  (new chisel3.stage.ChiselStage).emitVerilog(
    new DaddaTreeMultiplier(32),
    Array("--target-dir", "generated")
  )
  println("Verilog generation complete!")
}

