import chisel3._
import chisel3.util._

// Half adder: sum and carry of two bits. (The reduction below uses the
// inline halfAdder/fullAdder functions; this module is kept for reference.)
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

// Kogge-Stone parallel-prefix adder: resolves all carries in log2(width)
// stages (each stage doubles the span a carry is resolved over), instead of
// rippling bit by bit. Costs roughly width * log2(width) prefix cells.
class KoggeStoneAdder(val width: Int) extends Module {
  val io = IO(new Bundle {
    val a   = Input(UInt(width.W))
    val b   = Input(UInt(width.W))
    val cin = Input(Bool())
    val sum = Output(UInt(width.W))
    val cout = Output(Bool())
  })

  // Per-bit generate/propagate: g(i) = bit i creates a carry,
  // p(i) = bit i passes an incoming carry through.
  var g = (0 until width).map(i => io.a(i) & io.b(i)).toArray
  var p = (0 until width).map(i => io.a(i) ^ io.b(i)).toArray
  val p0 = p.clone() // original propagates, needed for the final sum XOR

  // Prefix network: bit i combines with bit i - offset; doubling the
  // offset each stage covers the full width in log2(width) stages.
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

  // Carry into bit i comes from the resolved span ending at bit i - 1.
  val carries = (0 until width).map { i =>
    if (i == 0) io.cin else g(i - 1) | (p(i - 1) & io.cin)
  }
  val sumBits = (0 until width).map(i => p0(i) ^ carries(i))

  io.sum := Cat(sumBits.reverse)
  io.cout := g(width - 1) | (p(width - 1) & io.cin)
}

// Dadda tree multiplier: partial products are compressed in parallel
// Dadda stages down to two rows, then added by the Kogge-Stone adder.
class DaddaTreeMultiplier(val width: Int) extends Module {
  val io = IO(new Bundle {
    val a   = Input(UInt(width.W))
    val b   = Input(UInt(width.W))
    val product = Output(UInt((2 * width).W))
  })

  // Dadda heights: 2, 3, 4, 6, 9, 13, 19, 28, ... (each is floor(3/2) of
  // the previous). Each stage compresses columns to the next lower height,
  // so stage count grows logarithmically (8 stages at 32 bits).
  def daddaHeights(maxHeight: Int): Seq[Int] = {
    var heights = Seq(2)
    while (heights.last < maxHeight) {
      heights = heights :+ (3 * heights.last / 2)
    }
    heights
  }

  // Partial products grouped by column (column i holds bits of weight 2^i).
  def generatePartialProducts(x: UInt, y: UInt): Seq[Seq[Bool]] = {
    val x_bool = x.asBools
    val y_bool = y.asBools.reverse

    val front = for (j <- 1 to width) yield (x_bool.drop(width - j)).zip(y_bool.take(j)).map({case (x, y) => x & y})
    val back = for (j <- 1 to width-1) yield (x_bool.take(width - j)).zip(y_bool.drop(j)).map({case (x, y) => x & y})

    (front ++ back).reverse
  }

  // Compressors: a full adder turns 3 column bits into 1 sum bit here
  // plus 1 carry to the next column; a half adder does the same for 2 bits.
  def fullAdder(a: Bool, b: Bool, cin: Bool): (Bool, Bool) = {
    val sum = a ^ b ^ cin
    val carry = (a & b) | (b & cin) | (a & cin)
    (sum, carry)
  }

  def halfAdder(a: Bool, b: Bool): (Bool, Bool) = {
    val sum = a ^ b
    val carry = a & b
    (sum, carry)
  }

  // One parallel Dadda stage: every column is compressed simultaneously
  // down to `targetHeight`, so a stage adds only one full-adder delay.
  // (Applying compressors one at a time instead would unroll into a serial
  // chain hundreds of adders deep.) A column's height includes carries
  // arriving from the previous column; an excess of e bits is removed with
  // e/2 full adders plus a half adder if e is odd.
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

  // Run stages from the largest Dadda height below the tallest column
  // down to height 2, leaving two rows for the final adder.
  def reducePartialProducts(partialProducts: Seq[Seq[Bool]]): Seq[Seq[Bool]] = {
    val maxHeight = partialProducts.map(_.length).max
    val targets = daddaHeights(maxHeight).filter(_ < maxHeight).reverse
    targets.foldLeft(partialProducts) { (columns, target) =>
      daddaStage(columns, target)
    }
  }

  // Collect the two remaining rows and add them with the Kogge-Stone adder.
  def prefixAdd(finalPartials: Seq[Seq[Bool]]): UInt = {
    val columns = finalPartials.padTo(2 * width, Seq.empty[Bool])
      .map(_.padTo(2, false.B))
    val row0 = Cat(columns.map(_(0)).reverse)
    val row1 = Cat(columns.map(_(1)).reverse)

    val adder = Module(new KoggeStoneAdder(2 * width))
    adder.io.a := row0
    adder.io.b := row1
    adder.io.cin := false.B

    // Product fits in 2*width bits, so the carry-out is always zero.
    adder.io.sum
  }

  val partials = generatePartialProducts(io.a, io.b)
  val reducedPartials = reducePartialProducts(partials)
  io.product := prefixAdd(reducedPartials)
}

// Emit the 32-bit instance to generated/.
object DaddaTreeMultiplier extends App {
  println("Starting Verilog generation...")
  (new chisel3.stage.ChiselStage).emitVerilog(
    new DaddaTreeMultiplier(32),
    Array("--target-dir", "generated")
  )
  println("Verilog generation complete!")
}

