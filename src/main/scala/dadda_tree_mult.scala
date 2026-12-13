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

  def dadda(j: Int): Int = {
    //Base case
    if (j == 1) 
    {
      2
    }
    else
    {
      3 * dadda(j - 1) / 2
    }
  }

  def highestStage(length: Int, answer: Int = 1): Int = {
    if (dadda(answer) >= length) {
      answer-1
    }
    else
    {
      highestStage(length, answer+1)
    }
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

  def reducePartialProducts(partialProducts: Seq[Seq[Bool]], targetHeight: Int): Seq[Seq[Bool]] = {
    val (_, backPartials) = partialProducts.splitAt(2)
    partialProducts match {
      case Seq(currentCol, nextCol, _*) => {
        if (currentCol.length <= targetHeight)
        {
          val nextPartial = backPartials match {
            case Seq() => Seq(nextCol)
            case _ => Seq(nextCol) ++ backPartials
          }
          Seq(currentCol) ++ reducePartialProducts(nextPartial, targetHeight)
        }
        else if (currentCol.length == targetHeight + 1)
        {
          val (_, rest) = currentCol.splitAt(2)
          val (sum, carry) = halfAdder(currentCol(0), currentCol(1))
          val reducedCol = sum +: rest
          val nextPartial = backPartials match {
            case Seq() => Seq(reducedCol) ++ Seq(carry +: nextCol)
            case _ => (Seq(reducedCol) ++ Seq(carry +: nextCol)) ++ backPartials
          }
          reducePartialProducts(nextPartial, targetHeight)
        }
        else
        {
          val (_, rest) = currentCol.splitAt(3)
          val (sum, carry) = fullAdder(currentCol(0), currentCol(1), currentCol(2))
          val reducedCol = sum +: rest
          val nextPartial = backPartials match {
            case Seq() => Seq(reducedCol) ++ Seq(carry +: nextCol)
            case _ => (Seq(reducedCol) ++ Seq(carry +: nextCol)) ++ backPartials
          }
          reducePartialProducts(nextPartial, targetHeight)
        }
      }
      case _ => partialProducts
    }
  }

  def flatten(column: Seq[Bool]): Seq[Bool] = {
    column.padTo(2, false.B)
  }

  def prefixAdd(finalPartials: Seq[Seq[Bool]]): UInt = {
    val flatPartials = finalPartials.map(flatten)
    val bool0 = for (i <- 0 until 2*width - 1) yield flatPartials(i)(0)
    val bool1 = for (i <- 0 until 2*width - 1) yield flatPartials(i)(1)

    val (num0, num1) = (Cat(bool0.reverse), Cat(bool1.reverse))
    val adder = Module(new KoggeStoneAdder(2*width-1))
    adder.io.a := num0
    adder.io.b := num1
    adder.io.cin := false.B
    
    Cat(adder.io.cout, adder.io.sum)
  }

  def finalPartialProducts(partialProducts: Seq[Seq[Bool]], stage: Int = highestStage(width)): Seq[Seq[Bool]] = {
    if (stage == 0)
    {
      partialProducts
    }
    else
    {
    val targetHeight = dadda(stage)
    val reducedPartials = reducePartialProducts(partialProducts, targetHeight)
    finalPartialProducts(reducedPartials, stage-1)
    }
  }

  val partials = generatePartialProducts(io.a, io.b)
  val reducedPartials = finalPartialProducts(partials)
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

