package com.github.luben.zstd

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatestplus.scalacheck.ScalaCheckPropertyChecks

import java.io._
import java.nio._
import java.nio.channels.FileChannel
import java.nio.channels.FileChannel.MapMode
import java.nio.charset.Charset
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import scala.annotation.unused
import scala.collection.mutable.WrappedArray
import scala.io._
import scala.util.Using

class ZstdSpec extends AnyFlatSpec with ScalaCheckPropertyChecks {

  implicit override val generatorDrivenConfig: PropertyCheckConfiguration =
    PropertyCheckConfiguration(minSize = 0, sizeRange = 130 * 1024)

  val levels = List(1, 3, 6, 9)

  for (level <- levels) {
    "Zstd" should s"should round-trip compression/decompression at level $level" in {
      forAll { input: Array[Byte] =>
        {
          val size        = input.length
          // Assumes that `Zstd.defaultCompressionLevel() == 3`.
          val compressed  = if (level != 3) Zstd.compress(input, level) else Zstd.compress(input)
          val decompressed = Zstd.decompress(compressed, size)
          input.toSeq == decompressed.toSeq && size == Zstd.decompressedSize(compressed) && size == Zstd.getFrameContentSize(compressed) && compressed.length == Zstd.findFrameCompressedSize(compressed)
        }
      }
    }

    it should s"should round-trip compression/decompression with manual array buffers at level $level" in {
      forAll { input: Array[Byte] =>
        {
          val size        = input.length
          val decompressed= new Array[Byte](size)
          val dstSize     = Zstd.compressBound(size).toInt

          val compressed  = new Array[Byte](dstSize)
          val csize       = Zstd.compressByteArray(compressed, 0, dstSize, input, 0, size, level)
          if (Zstd.isError(csize)) sys.error(Zstd.getErrorName(csize))
          val dsize       = Zstd.decompressByteArray(decompressed, 0, size, compressed, 0, csize.toInt)
          if (Zstd.isError(dsize)) sys.error(Zstd.getErrorName(dsize))
          size == dsize && input.toSeq == decompressed.toSeq && size == Zstd.decompressedSize(compressed) && size == Zstd.getFrameContentSize(compressed) && compressed.length == Zstd.findFrameCompressedSize(compressed)
        }
      }
    }

    it should s"round-trip compression/decompression with ByteBuffers at level $level" in {
      forAll { input: Array[Byte] =>
        {
          val size        = input.length
          val inputBuffer = ByteBuffer.allocateDirect(size)
          inputBuffer.put(input)
          inputBuffer.flip()
          val compressedBuffer = ByteBuffer.allocateDirect(Zstd.compressBound(size).toInt)
          // Assumes that `Zstd.defaultCompressionLevel() == 3`.
          val compressedSize = if (level != 3)
            Zstd.compress(compressedBuffer, inputBuffer, level)
          else
            Zstd.compress(compressedBuffer, inputBuffer)
          compressedBuffer.flip()
          val decompressedBuffer = ByteBuffer.allocateDirect(size)
          val decompressedSize = Zstd.decompress(decompressedBuffer, compressedBuffer)
          assert(decompressedSize == input.length)

          inputBuffer.rewind()
          compressedBuffer.rewind()
          decompressedBuffer.flip()

          val comparison = inputBuffer.compareTo(decompressedBuffer)
          val result = comparison == 0 && Zstd.decompressedSize(compressedBuffer) == decompressedSize && Zstd.getFrameContentSize(compressedBuffer) == decompressedSize && Zstd.findFrameCompressedSize(compressedBuffer) == (compressedBuffer.limit() - compressedBuffer.position())
          result
        }
      }
    }

    it should s"compress with a byte[] and uncompress with a ByteBuffer $level" in {
      forAll { input: Array[Byte] =>
        val size = input.length
        val compressed = Zstd.compress(input, level)

        val decompressedBuffer = ByteBuffer.allocateDirect(size)
        val decompressedSize = Zstd.decompress(decompressedBuffer, compressed);
        val decompressed = new Array[Byte](decompressedSize)
        decompressedBuffer.flip();
        decompressedBuffer.get(decompressed)
        input.toSeq == decompressed.toSeq
      }
    }

    it should s"compress with a ByteBuffer and uncompress with a byte[] $level" in {
      forAll { input: Array[Byte] =>
        val size        = input.length
        val inputBuffer = ByteBuffer.allocateDirect(size)
        inputBuffer.put(input)
        inputBuffer.flip()
        val compressedBuffer = Zstd.compress(inputBuffer, level)

        val decompressed = new Array[Byte](size)
        Zstd.decompress(decompressed, compressedBuffer)
        input.toSeq == decompressed.toSeq
      }
    }
  }

  it should s"honor non-zero position and limit values in ByteBuffers" in {
    forAll { input: Array[Byte] =>
      val size = input.length

      //The test here is to compress the input at each of the designated levels, with each new compressed version
      //being added to the same buffer as the one before it, one after the other.  Then decompress the same way.
      //This verifies that the ByteBuffer-based versions behave the way one expects, honoring and updating position
      //and limit as they go
      val inputBuffer = ByteBuffer.allocateDirect(size)
      inputBuffer.put(input)
      inputBuffer.flip()
      val compressedBuffer = ByteBuffer.allocateDirect(Zstd.compressBound(size).toInt * levels.size)
      val decompressedBuffer = ByteBuffer.allocateDirect(size * levels.size)

      val compressedSizes = for (level <- levels) yield {
        inputBuffer.rewind()

        val oldCompressedPosition = compressedBuffer.position()
        val oldInputPosition = inputBuffer.position()

        val compressedSize = Zstd.compress(compressedBuffer, inputBuffer, level)

        assert(inputBuffer.position() == oldInputPosition + size)
        assert(compressedBuffer.position() == oldCompressedPosition + compressedSize)

        compressedSize
      }

      compressedBuffer.flip()
      for ((level, compressedSize) <- levels.zip(compressedSizes)) {
        val oldCompressedPosition = compressedBuffer.position()
        val oldDecompressedPosition = decompressedBuffer.position()

        //This isn't using the streaming mode, so zstd expects the entire contents of the buffer to be one
        //zstd compressed output.  For this test we've stacked the compressed outputs one after the other.
        //Use limit to mark where the end of this particular compresssed output can be found.
        //Note that the duplicate() call doesn't copy memory; it just makes a duplicate ByteBuffer pointing to the same
        //location in memory
        val thisChunkBuffer = compressedBuffer.duplicate()
        thisChunkBuffer.limit(thisChunkBuffer.position() + compressedSize)
        val decompressedSize = Zstd.decompress(decompressedBuffer, thisChunkBuffer)

        assert(decompressedSize == input.length)
        compressedBuffer.position(thisChunkBuffer.position)
        assert(compressedBuffer.position() == oldCompressedPosition + compressedSize)
        assert(decompressedBuffer.position() == oldDecompressedPosition + size)
      }

      //At this point the decompressedBuffer's position should equal it's limit.
      //flip it and verify it has one copy of the input for each of the levels that were compressed
      assert(decompressedBuffer.hasRemaining == false)
      decompressedBuffer.flip()

      for (level <- levels) {
        val slice = decompressedBuffer.slice()
        slice.limit(size)
        inputBuffer.rewind()

        val expected = new Array[Byte](size)
        inputBuffer.get(expected)
        val actual = new Array[Byte](size)
        slice.get(actual)

        assert(actual.toSeq == expected.toSeq)
        decompressedBuffer.position(decompressedBuffer.position() + size)
      }

      assert(decompressedBuffer.position() == levels.size * size)
      assert(!decompressedBuffer.hasRemaining)
      true
    }
  }

  it should "fail to compress when the destination buffer is too small" in {
    forAll { input: Array[Byte] =>
      val size = input.length
      val compressedSize = Zstd.compress(input, 3).length
      val compressedBuffer = ByteBuffer.allocateDirect(compressedSize.toInt - 1)
      val inputBuffer = ByteBuffer.allocateDirect(size)
      inputBuffer.put(input)
      inputBuffer.flip()

      val e = intercept[ZstdException] {
        Zstd.compress(compressedBuffer, inputBuffer, 3)
      }

      e.getErrorCode() == Zstd.errDstSizeTooSmall() && e.getMessage().contains("Destination buffer is too small")
    }
  }

  it should "fail to decompress when the destination buffer is too small" in {
    forAll { input: Array[Byte] =>
      whenever (input.length > 0) {
        val size = input.length
        val compressedSize = Zstd.compressBound(size.toLong)
        val inputBuffer = ByteBuffer.allocateDirect(size)
        inputBuffer.put(input)
        inputBuffer.flip()
        val compressedBuffer = Zstd.compress(inputBuffer, 1)
        val decompressedBuffer = ByteBuffer.allocateDirect(size - 1)

        val e = intercept[ZstdException] {
          Zstd.decompress(decompressedBuffer, compressedBuffer)
        }

        e.getErrorCode() == Zstd.errDstSizeTooSmall() && e.getMessage().contains("Destination buffer is too small")
      }
    }
  }

  for (level <- levels) {
    "ZstdInputStream" should s"should round-trip compression/decompression at level $level" in {
      forAll { input: Array[Byte] =>
        val size  = input.length
        val os    = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
        val zos   = new ZstdOutputStream(os).setLevel(level).setCloseFrameOnFlush(false)
        val block = 128 * 1024
        var ptr   = 0
        while (ptr < size) {
          val chunk = if (size - ptr > block) block else size - ptr
          zos.write(input, ptr, chunk)
          ptr += chunk
        }
        zos.close
        val compressed = os.toByteArray
        // now decompress
        val is    = new ByteArrayInputStream(compressed)
        val zis   = new ZstdInputStream(is)
        val output= Array.fill[Byte](size)(0)
        ptr       = 0

        while (ptr < size) {
          val chunk = if (size - ptr > block) block else size - ptr
          zis.read(output, ptr, chunk)
          ptr += chunk
        }
        zis.close
        if (input.toSeq != output.toSeq) {
          println(s"AT SIZE $size")
          println(input.toSeq + "!=" + output.toSeq)
          println("COMPRESSED: " + compressed.toSeq)
        }
        input.toSeq == output.toSeq
      }
    }
  }

  for (level <- levels) {
    "ZstdInputStreamMT" should s"should round-trip compression/decompression at level $level" in {
      forAll { input: Array[Byte] =>
        val size  = input.length
        val os    = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
        val zos   = new ZstdOutputStream(os)
        zos.setLevel(level)
        zos.setWorkers(4)
        val block = 128 * 1024
        var ptr   = 0
        while (ptr < size) {
          val chunk = if (size - ptr > block) block else size - ptr
          zos.write(input, ptr, chunk)
          ptr += chunk
        }
        zos.close
        val compressed = os.toByteArray
        // now decompress
        val is    = new ByteArrayInputStream(compressed)
        val zis   = new ZstdInputStream(is)
        val output= Array.fill[Byte](size)(0)
        ptr       = 0

        while (ptr < size) {
          val chunk = if (size - ptr > block) block else size - ptr
          zis.read(output, ptr, chunk)
          ptr += chunk
        }
        zis.close
        if (input.toSeq != output.toSeq) {
          println(s"AT SIZE $size")
          println(input.toSeq + "!=" + output.toSeq)
          println("COMPRESSED: " + compressed.toSeq)
        }
        input.toSeq == output.toSeq
      }
    }
  }

  "ZstdInputStream" should s"should round-trip compression/decompression with BufferPool that returns buffers with arrayOffset() != 0" in {
    forAll { input: Array[Byte] =>
      val bufferPool = new BufferPool {
        override def get(capacity: Int): ByteBuffer = {
          // expose a slice of this buffer
          ByteBuffer.allocate(capacity + 10).position(10).slice()
        }

        override def release(buffer: ByteBuffer): Unit = {
          // pass
        }
      }
      val size  = input.length
      val os    = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
      val zos   = new ZstdOutputStream(os, bufferPool).setCloseFrameOnFlush(false)
      val block = 128 * 1024
      var ptr   = 0
      while (ptr < size) {
        val chunk = if (size - ptr > block) block else size - ptr
        zos.write(input, ptr, chunk)
        ptr += chunk
      }
      zos.close
      val compressed = os.toByteArray
      // now decompress
      val is    = new ByteArrayInputStream(compressed)
      val zis   = new ZstdInputStream(is, bufferPool)
      val output= Array.fill[Byte](size)(0)
      ptr       = 0

      while (ptr < size) {
        val chunk = if (size - ptr > block) block else size - ptr
        zis.read(output, ptr, chunk)
        ptr += chunk
      }
      zis.close
      if (input.toSeq != output.toSeq) {
        println(s"AT SIZE $size")
        println(input.toSeq + "!=" + output.toSeq)
        println("COMPRESSED: " + compressed.toSeq)
      }
      input.toSeq == output.toSeq
    }
  }

  "ZstdInputStream" should s"should round-trip compression/decompression with BufferPool that returns buffers with position() != 0" in {
    forAll { input: Array[Byte] =>
      val bufferPool = new BufferPool {
        override def get(capacity: Int): ByteBuffer = {
          // expose the middle of this buffer
          ByteBuffer.allocate(capacity + 20).position(10).limit(capacity + 10)
        }

        override def release(buffer: ByteBuffer): Unit = {
          // pass
        }
      }
      val size  = input.length
      val os    = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
      val zos   = new ZstdOutputStream(os, bufferPool).setCloseFrameOnFlush(false)
      val block = 128 * 1024
      var ptr   = 0
      while (ptr < size) {
        val chunk = if (size - ptr > block) block else size - ptr
        zos.write(input, ptr, chunk)
        ptr += chunk
      }
      zos.close
      val compressed = os.toByteArray
      // now decompress
      val is    = new ByteArrayInputStream(compressed)
      val zis   = new ZstdInputStream(is, bufferPool)
      val output= Array.fill[Byte](size)(0)
      ptr       = 0

      while (ptr < size) {
        val chunk = if (size - ptr > block) block else size - ptr
        zis.read(output, ptr, chunk)
        ptr += chunk
      }
      zis.close
      if (input.toSeq != output.toSeq) {
        println(s"AT SIZE $size")
        println(input.toSeq + "!=" + output.toSeq)
        println("COMPRESSED: " + compressed.toSeq)
      }
      input.toSeq == output.toSeq
    }
  }

  for (direct <- List(false, true)) {
    "buffer decompression streams" should s"reject a read-only target without consuming input (direct=$direct)" in {
      val input = "read-only destination".getBytes("UTF-8")
      val compressed = Zstd.compress(input)
      val source = if (direct) ByteBuffer.allocateDirect(compressed.length) else ByteBuffer.allocate(compressed.length)
      source.put(compressed)
      source.flip()
      val target = if (direct) ByteBuffer.allocateDirect(input.length + 3) else ByteBuffer.allocate(input.length + 3)
      target.position(3)
      val readOnlyTarget = target.asReadOnlyBuffer()

      Using.Manager { use =>
        val stream: BaseZstdBufferDecompressingStreamNoFinalizer = use(
          if (direct) new ZstdDirectBufferDecompressingStreamNoFinalizer(source)
          else new ZstdBufferDecompressingStreamNoFinalizer(source)
        )
        assertThrows[IllegalArgumentException] {
          stream.read(readOnlyTarget)
        }
        assert(source.position() == 0)
        assert(readOnlyTarget.position() == 3)
        for (i <- 0 until target.capacity()) assert(target.get(i) == 0)

        assert(stream.read(target) == input.length)
        target.flip()
        target.position(3)
        val output = new Array[Byte](input.length)
        target.get(output)
        assert(output.toSeq == input.toSeq)
      }.get
    }
  }

  for (level <- levels) {
    "ZstdDirectBufferDecompressingStream" should s"should round-trip compression/decompression at level $level" in {
      forAll { input: Array[Byte] =>
        val size  = input.length
        val os    = ByteBuffer.allocateDirect(Zstd.compressBound(size.toLong).toInt)

        // compress
        val ib    = ByteBuffer.allocateDirect(size)
        ib.put(input)
        val osw = new ZstdDirectBufferCompressingStream(os, level)
        ib.flip
        osw.compress(ib)
        osw.close
        os.flip

        // for debugging
        val bytes = new Array[Byte](os.limit())
        os.get(bytes)
        os.rewind()


        // now decompress
        val zis   = new ZstdDirectBufferDecompressingStream(os)
        val output= Array.fill[Byte](size)(0)
        val block = ByteBuffer.allocateDirect(128 * 1024)
        var offset = 0
        while (zis.hasRemaining) {
          block.clear()
          val read = zis.read(block)
          block.flip()
          block.get(output, offset, read)
          offset += read
        }
        zis.close
        if (input.toSeq != output.toSeq) {
          println(s"AT SIZE $size")
          println(input.toSeq + "!=" + output.toSeq)
          println("COMPRESSED: " + bytes.toSeq)
        }
        input.toSeq == output.toSeq
      }
    }
  }

  for (level <- levels) {
    "ZstdInputStream in continuous mode" should s"should round-trip using streaming API with unfinished chunks at level $level" in {
      forAll { input: Array[Byte] =>
        val size  = input.length
        val os    = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
        val zos   = new ZstdOutputStream(os, level)
        val block = 128 * 1024
        var ptr   = 0
        while (ptr < size) {
          val chunk = if (size - ptr > block) block else size - ptr
          zos.write(input, ptr, chunk)
          ptr += chunk
        }
        zos.close
        val compressed = os.toByteArray
        // now decompress
        val is    = new ByteArrayInputStream(compressed)
        val zis   = new ZstdInputStream(is).setContinuous(true);
        val output= Array.fill[Byte](size)(0)
        ptr       = 0

        while (ptr < size) {
          val chunk = if (size - ptr > block) block else size - ptr
          zis.read(output, ptr, chunk)
          ptr += chunk
        }
        zis.close
        if (input.toSeq != output.toSeq) {
          println(s"AT SIZE $size")
          println(input.toSeq + "!=" + output.toSeq)
          println("COMPRESSED: " + compressed.toSeq)
        }
        input.toSeq == output.toSeq
      }
    }

    "ZstdInputStream in continuous mode" should s"not block when the stream ends unexpectedly at level $level" in {
      forAll { input: Array[Byte] =>
        val size = input.length
        val os = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
        val zos = new ZstdOutputStream(os, level)
        zos.write(input)
        zos.close
        val compressed = os.toByteArray
        // Cut the stream arbitrarily short by returning only part of the available data at first.
        var releaseRemainingData = false
        class IncrementalInputStream(bytes: Array[Byte], truncationAmount: Int) extends ByteArrayInputStream(bytes) {
          var firstRead = true
          override def read(b: Array[Byte], off: Int, len: Int): Int = {
            if (firstRead) {
              firstRead = false
              super.read(b, off, Math.max(available() - truncationAmount, 0))
            } else if (releaseRemainingData) {
              super.read(b, off, truncationAmount)
            } else {
              -1
            }
          }

          override def read(): Int = {
            throw new IllegalStateException()
          }
        }
        val arbitraryTruncationAmount = 7
        val is = new IncrementalInputStream(compressed, arbitraryTruncationAmount)
        val zis = new ZstdInputStream(is).setContinuous(true);
        val output = Array.fill[Byte](size)(0)
        // Read the incomplete data.
        val amountRead = Math.max(0, zis.read(output))
        // Read the rest of the data and assert that the entire input was decompressed.
        releaseRemainingData = true
        zis.read(output, amountRead, size - amountRead)
        zis.close
        if (input.toSeq != output.toSeq) {
          println(s"AT SIZE $size")
          println(input.toSeq + "!=" + output.toSeq)
          println("COMPRESSED: " + compressed.toSeq)
        }
        input.toSeq == output.toSeq
      }
    }
  }

  for (level <- levels)
    "ZstdInputStream" should s"be able to consume files compressed by the zstd binary at level $level" in {
      val orig = new File("src/test/resources/xml")
      val file = new File(s"src/test/resources/xml-$level.zst")
      val fis  = new FileInputStream(file)
      val zis  = new ZstdInputStream(fis)
      assert(!zis.markSupported)
      assert(zis.available > 0)
      assert(zis.skip(0) == 0)
      val length = orig.length.toInt
      val buff = Array.fill[Byte](length)(0)
      var pos  = 0;
      while (pos < length) {
        pos += zis.read(buff, pos, length - pos)
      }

      val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
      if(original != buff.toSeq)
        sys.error(s"Failed")
      assert(zis.available == 0)
    }

  for (level <- levels) // the worst case
    it should s"be able to consume 1 byte at a time files compressed by the zstd binary at level $level" in {
      val orig = new File("src/test/resources/xml")
      val file = new File(s"src/test/resources/xml-$level.zst")
      val fis  = new FileInputStream(file)
      val zis  = new ZstdInputStream(fis)
      val length = orig.length.toInt
      val buff = Array.fill[Byte](length)(0)
      var pos  = 0
      val block = 1
      while (pos < length) {
        val remain = length - pos;
        val toRead = if (remain > block) block else remain
        pos += zis.read(buff, pos, toRead)
      }

      val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
      if(original != buff.toSeq)
        sys.error(s"Failed")
    }

  it should s"be able to consume 2 frames in a file compressed by the zstd binary" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File(s"src/test/resources/xml-1x2.zst")
    val fis  = new FileInputStream(file)
    val zis  = new ZstdInputStream(fis)
    assert(!zis.markSupported)
    assert(zis.available > 0)
    assert(zis.skip(0) == 0)
    val length = orig.length.toInt
    val buff = Array.fill[Byte](length)(0)
    var pos  = 0;
    while (pos < length) {
      pos += zis.read(buff, pos, length - pos)
    }

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
    if(original != buff.toSeq)
      sys.error(s"Failed")
    assert(zis.available == 0)
  }

  for (level <- levels) // the worst case
    "ZstdDirectBufferDecompressingStream" should s"be able to produce 1 byte at a time files compressed by the zstd binary at level $level" in {
      val orig = new File("src/test/resources/xml")
      val file = new File(s"src/test/resources/xml-$level.zst")
      val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
      val zis  = new ZstdDirectBufferDecompressingStream(channel.map(MapMode.READ_ONLY, 0, channel.size))
      val length = orig.length.toInt
      val buff = Array.fill[Byte](length)(0)
      var pos  = 0
      val block = ByteBuffer.allocateDirect(1)
      while (pos < length && zis.hasRemaining) {
        block.clear
        val read = zis.read(block)
        if (read != 1) {
          sys.error(s"Failed reading compressed file before end")
        }
        block.flip()
        buff.update(pos, block.get())
        pos += 1
      }

      val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
      if(original != buff.toSeq)
        sys.error(s"Failed")
    }

  for (level <- levels) // the worst case
    it should s"be able to read 1 byte at a time files compressed by the zstd binary at level $level" in {
      val orig = new File("src/test/resources/xml")
      val file = new File(s"src/test/resources/xml-$level.zst")
      val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
      val actualBuffer  = channel.map(MapMode.READ_ONLY, 0, channel.size)
      val smallBuffer = ByteBuffer.allocateDirect(1)
      while (smallBuffer.hasRemaining) {
        smallBuffer.put(actualBuffer.get())
      }
      smallBuffer.flip()
      val zis  = new ZstdDirectBufferDecompressingStream(smallBuffer) {
        override protected def refill(toRefill: ByteBuffer) : ByteBuffer = {
          if (actualBuffer.hasRemaining) {
            toRefill.clear()
            while (toRefill.hasRemaining && actualBuffer.hasRemaining) {
              toRefill.put(actualBuffer.get())
            }
            toRefill.flip()
          }
          return toRefill
        }
      }
      val length = orig.length.toInt
      val buff = Array.fill[Byte](length)(0)
      val block = ByteBuffer.allocateDirect(length)
      while (zis.hasRemaining) {
        zis.read(block)
      }
      block.flip()
      block.get(buff)

      val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
      if(original != buff.toSeq)
        sys.error(s"Failed")
    }

  it should s"decompress using decompress(byte[]) function" in {
    val orig = new File("src/test/resources/xml")
    val file = new File("src/test/resources/xml-1-sized.zst")
    val fis  = new FileInputStream(file)
    val compressedBuff = fis.readAllBytes()
    fis.close()

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

    val buff = Zstd.decompress(compressedBuff)

    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"decompress combined using decompress(byte[]) function" in {
    val orig = new File("src/test/resources/xmlsmall-xml")
    val file = new File("src/test/resources/xml-sized-combined.zst")
    val fis  = new FileInputStream(file)
    val compressedBuff = fis.readAllBytes()
    fis.close()

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

    val buff = Zstd.decompress(compressedBuff)

    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"throw content size is unknown using decompress(byte[]) function" in {
    val file = new File(s"src/test/resources/xml-1.zst")
    val fis = new FileInputStream(file)
    val compressedBuff = fis.readAllBytes()
    fis.close()

    assertThrows[ZstdException] {
      Zstd.decompress(compressedBuff)
    }
  }

  it should s"throw content size is unknown using decompressFrame(byte[]) function" in {
    val file = new File(s"src/test/resources/xml-1.zst")
    val fis = new FileInputStream(file)
    val compressedBuff = fis.readAllBytes()
    fis.close()

    assertThrows[ZstdException] {
      Zstd.decompressFrame(compressedBuff)
    }
  }

  // requires different compressed files in a row, so xmlsmall added
  it should s"decompress second frame using decompressFrame(byte[], int) function" in {
    val file = new File(s"src/test/resources/xml-sized-combined.zst")
    val fis = new FileInputStream(file)
    val compressedBuff = fis.readAllBytes()
    fis.close()

    // xmlsmall frame
    val firstFrameSize = Zstd.findFrameCompressedSize(compressedBuff)
    // xml frame
    val buff = Zstd.decompressFrame(compressedBuff, firstFrameSize.toInt)

    val orig = new File("src/test/resources/xml")
    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"be able to consume 2 frames using decompress(byte[]) function" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File(s"src/test/resources/xml-1-sizedx2.zst")
    val fis  = new FileInputStream(file)

    val compressedBuff = fis.readAllBytes()
    fis.close()

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

    val buff = Zstd.decompress(compressedBuff)

    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"decompress using decompressFrame(byte[]) function" in {
    val orig = new File("src/test/resources/xml")
    val file = new File(s"src/test/resources/xml-1-sized.zst")
    val fis  = new FileInputStream(file)

    val compressedBuff = fis.readAllBytes()
    fis.close()

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

    val buff = Zstd.decompressFrame(compressedBuff)

    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"be able to consume 2 frames in a file compressed by the zstd binary" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File(s"src/test/resources/xml-1x2.zst")

    val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
    val zis  = new ZstdDirectBufferDecompressingStream(channel.map(MapMode.READ_ONLY, 0, channel.size))
    val length = orig.length.toInt

    val window = ByteBuffer.allocateDirect(length)
    while (zis.hasRemaining) {
      zis.read(window)
    }

    val buff = new Array[Byte](length)
    window.flip()
    window.get(buff)

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"be able to consume 2 frames even when they are exactly at the buffers limit" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File(s"src/test/resources/xml-1x2.zst")
    val length = orig.length.toInt

    val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
    val readBuffer = channel.map(MapMode.READ_ONLY, 0, channel.size)
    val zis  = new ZstdDirectBufferDecompressingStream(readBuffer)

    val window = ByteBuffer.allocateDirect(length)
    zis.read(window)
    val firstFrameEnd = readBuffer.position()
    zis.read(window)
    if (zis.hasRemaining) {
      sys.error(s"Failed for one big buffer, two reads should be enough")
    }
    zis.close()

    val readBuffer2 = channel.map(MapMode.READ_ONLY, 0, firstFrameEnd);
    val zis2  = new ZstdDirectBufferDecompressingStream(readBuffer2) {
      override protected def refill(toRefill: ByteBuffer) : ByteBuffer = {
        if (toRefill eq readBuffer2) {
          val offset = firstFrameEnd - toRefill.remaining()
          return channel.map(MapMode.READ_ONLY, offset, channel.size - offset)
        }
        return toRefill
      }
    }

    window.clear()

    zis2.read(window)
    zis2.read(window)
    if (zis2.hasRemaining) {
      sys.error(s"Failed, two reads should be enough")
    }
    zis2.close()


    val buff = new Array[Byte](length)
    window.flip()
    window.get(buff)

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"be able to consume 2 frames from channel" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File("src/test/resources/xml-1x2.zst")
    val length = orig.length.toInt

    val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
    val readBuffer = ByteBuffer.allocateDirect(4096)
    readBuffer.clear().flip()
    val zis  = new ZstdDirectBufferDecompressingStream(readBuffer) {
      override protected def refill(toRefill: ByteBuffer) : ByteBuffer = {
        toRefill.clear()
        channel.read(toRefill)
        toRefill.flip()
        return toRefill
      }
    }

    val result = ByteBuffer.allocateDirect(length)
    val outChan = new java.nio.channels.WritableByteChannel {
      override def close(): Unit = result.flip()
      override def isOpen() = true
      override def write(src: ByteBuffer): Int = {
        val pos = src.position()
        result.put(src)
        src.position() - pos
      }
    }

    val outBuffer = ByteBuffer.allocateDirect(4096)

    while (zis.hasRemaining) {
      outBuffer.clear()
      zis.read(outBuffer)
      outBuffer.flip()
      while(outBuffer.remaining() > 0) {
        outChan.write(outBuffer)
      }
    }
    outChan.close()

    val buff = new Array[Byte](result.remaining())
    result.get(buff)

    val original = Source.fromFile(orig)(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)
    if(original != buff.toSeq)
      sys.error(s"Failed")
  }

  for (level <- levels) // the worst case
    "ZstdBufferDecompressingStream" should s"be able to produce 1 byte at a time files compressed by the zstd binary at level $level" in {
      val orig = new File("src/test/resources/xml")
      val file = new File(s"src/test/resources/xml-$level.zst")
      val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
      // write some garbage bytes at the beginning of buffer containing compressed data to prove that
      // this buffer's position doesn't have to start from 0.
      val garbageBytes = "garbage bytes".getBytes(Charset.defaultCharset())
      // add some extra bytes to the underlying array of the ByteBuffer. The ByteBuffer view does not include these
      // extra bytes. These are added to the underlying array to test for scenarios where the ByteBuffer view is a slice
      // of the underlying array.
      val extraBytes = "extra bytes".getBytes(Charset.defaultCharset())
      // Create a read buffer with extraBytes, we will later carve a slice out of it to store the compressed data.
      val bigReadBuffer = ByteBuffer.allocate(channel.size().toInt + garbageBytes.length + extraBytes.length)
      bigReadBuffer.put(extraBytes)
      val readBuffer = bigReadBuffer.slice()
      readBuffer.put(garbageBytes)
      channel.read(readBuffer)
      // set pos to 0 and limit to containing bytes
      readBuffer.flip()
      // advance the position after garbage data
      readBuffer.position(garbageBytes.length)

      val zis = new ZstdBufferDecompressingStream(readBuffer)
      val length = orig.length.toInt
      val buff = Array.fill[Byte](length)(0)
      var pos = 0
      // write some garbage bytes at the beginning of buffer containing uncompressed data to prove that
      // this buffer's position doesn't have to start from 0.
      val bigBlock = ByteBuffer.allocate(1 + garbageBytes.length + extraBytes.length)
      bigBlock.put(extraBytes)
      var block = bigBlock.slice()
      while (pos < length && zis.hasRemaining) {
        block.clear
        block.put(garbageBytes)
        val read = zis.read(block)
        if (read != 1) {
          sys.error(s"Failed reading compressed file before end. Bytes read: $read")
        }
        block.flip()
        // advance the position after garbage data
        block.position(garbageBytes.length);
        buff.update(pos, block.get())
        pos += 1
      }

      val original = Source.fromFile(orig)(Codec.ISO8859).map { char => char.toByte }.to(WrappedArray)
      if (original != buff.toSeq)
        sys.error(s"Failed")
    }

  for (level <- levels) // the worst case
    it should s"be able to read 1 byte at a time files compressed by the zstd binary at level $level" in {
      val orig = new File("src/test/resources/xml")
      val file = new File(s"src/test/resources/xml-$level.zst")
      val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
      val actualBuffer = channel.map(MapMode.READ_ONLY, 0, channel.size)
      val smallBuffer = ByteBuffer.allocate(1)
      while (smallBuffer.hasRemaining) {
        smallBuffer.put(actualBuffer.get())
      }
      smallBuffer.flip()
      val zis = new ZstdBufferDecompressingStream(smallBuffer) {
        override protected def refill(toRefill: ByteBuffer): ByteBuffer = {
          if (actualBuffer.hasRemaining) {
            toRefill.clear()
            while (toRefill.hasRemaining && actualBuffer.hasRemaining) {
              toRefill.put(actualBuffer.get())
            }
            toRefill.flip()
          }
          return toRefill
        }
      }
      val length = orig.length.toInt
      val buff = Array.fill[Byte](length)(0)
      val block = ByteBuffer.allocate(length)
      while (zis.hasRemaining) {
        zis.read(block)
      }
      block.flip()
      block.get(buff)

      val original = Source.fromFile(orig)(Codec.ISO8859).map { char => char.toByte }.to(WrappedArray)
      if (original != buff.toSeq)
        sys.error(s"Failed")
    }


  it should s"be able to consume 2 frames in a file compressed by the zstd binary" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File(s"src/test/resources/xml-1x2.zst")
    val fis = new FileInputStream(file)

    val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
    val readBuffer = ByteBuffer.allocate(channel.size().toInt)
    channel.read(readBuffer)
    readBuffer.flip()
    val zis = new ZstdBufferDecompressingStream(readBuffer)
    val length = orig.length.toInt

    val window = ByteBuffer.allocate(length)
    while (zis.hasRemaining) {
      zis.read(window)
    }

    val buff = new Array[Byte](length)
    window.flip()
    window.get(buff)

    val original = Source.fromFile(orig)(Codec.ISO8859).map { char => char.toByte }.to(WrappedArray)
    if (original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"be able to consume 2 frames even when they are exactly at the buffers limit" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File(s"src/test/resources/xml-1x2.zst")
    val length = orig.length.toInt

    val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
    val readBuffer = ByteBuffer.allocate(channel.size().toInt)
    channel.read(readBuffer)
    readBuffer.flip()
    val zis = new ZstdBufferDecompressingStream(readBuffer)

    val window = ByteBuffer.allocate(length)
    zis.read(window)
    val firstFrameEnd = readBuffer.position()
    zis.read(window)
    if (zis.hasRemaining) {
      sys.error(s"Failed for one big buffer, two reads should be enough")
    }
    zis.close()

    // create a buffer with contents of first frame
    val readBufferWithFirstFrame = readBuffer.rewind().duplicate().limit(firstFrameEnd).slice()
    var refilled = false
    val zis2 = new ZstdBufferDecompressingStream(readBufferWithFirstFrame) {
      override protected def refill(toRefill: ByteBuffer): ByteBuffer = {
        if (!refilled) {
          val offset = firstFrameEnd - toRefill.remaining()
          readBuffer.rewind().position(offset)
          if (readBuffer.hasRemaining) {
            toRefill.clear()
            while (toRefill.hasRemaining && readBuffer.hasRemaining) {
              toRefill.put(readBuffer.get())
            }
            toRefill.flip()
          }
          refilled = true
        }
        return toRefill
      }
    }

    window.clear()

    zis2.read(window)
    zis2.read(window)
    if (zis2.hasRemaining) {
      sys.error(s"Failed, two reads should be enough")
    }
    zis2.close()


    val buff = new Array[Byte](length)
    window.flip()
    window.get(buff)

    val original = Source.fromFile(orig)(Codec.ISO8859).map { char => char.toByte }.to(WrappedArray)
    if (original != buff.toSeq)
      sys.error(s"Failed")
  }

  it should s"be able to consume 2 frames from channel" in {
    val orig = new File("src/test/resources/xmlx2")
    val file = new File("src/test/resources/xml-1x2.zst")
    val length = orig.length.toInt

    val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
    val readBuffer = ByteBuffer.allocate(4096)
    readBuffer.clear().flip()
    val zis = new ZstdBufferDecompressingStream(readBuffer) {
      override protected def refill(toRefill: ByteBuffer): ByteBuffer = {
        toRefill.clear()
        channel.read(toRefill)
        toRefill.flip()
        return toRefill
      }
    }

    val result = ByteBuffer.allocate(length)
    val outChan = new java.nio.channels.WritableByteChannel {
      override def close(): Unit = result.flip()

      override def isOpen() = true

      override def write(src: ByteBuffer): Int = {
        val pos = src.position()
        result.put(src)
        src.position() - pos
      }
    }

    val outBuffer = ByteBuffer.allocate(4096)

    while (zis.hasRemaining) {
      outBuffer.clear()
      zis.read(outBuffer)
      outBuffer.flip()
      while (outBuffer.remaining() > 0) {
        outChan.write(outBuffer)
      }
    }
    outChan.close()

    val buff = new Array[Byte](result.remaining())
    result.get(buff)

    val original = Source.fromFile(orig)(Codec.ISO8859).map { char => char.toByte }.to(WrappedArray)
    if (original != buff.toSeq)
      sys.error(s"Failed")
  }


  "ZstdInputStream" should s"do nothing on double close but throw on reading of closed stream" in {
    val file = new File(s"src/test/resources/xml-1x2.zst")
    val fis  = new FileInputStream(file)
    val zis  = new ZstdInputStream(fis)
    zis.close()
    zis.close()
    assertThrows[IOException] {
      val buff = Array.fill[Byte](100)(0)
      zis.read(buff, 0, 100)
    }
  }

  "ZstdOutputStream" should s"do nothing on double close but throw on writing on closed stream" in {
    val os  = new ByteArrayOutputStream(100)
    val zos = new ZstdOutputStream(os, 1)
    zos.close()
    zos.close()
    assertThrows[IOException] {
      zos.write("foo".toArray.map(_.toByte))
    }
  }

  "ZstdOutputStream" should s"do not cause a segmentation fault in setDict(ZstdDictCompress)" in {
    val os  = new ByteArrayOutputStream(100)
    val zos = new ZstdOutputStream(os)
    assertThrows[ZstdIOException] {
      zos.setDict(null.asInstanceOf[ZstdDictCompress])
    }
  }

  "Zstd" should s"do not cause a segmentation fault in loadFastDictDecompress()" in {
    val zin = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(Array[Byte]()))
    assertThrows[ZstdIOException] {
      zin.setDict(null.asInstanceOf[ZstdDictDecompress])
    }
    // Avoid:
    // 0 0x0000000103a067c8 AccessInternal::PostRuntimeDispatch<G1BarrierSet::AccessBarrier<548964ull, G1BarrierSet>, (AccessInternal::BarrierType)2, 548964ull>::oop_access_barrier(void*) + 8 in libjvm.dylib
    // 1 0x0000000103daa0f8 jni_GetObjectClass + 184 in libjvm.dylib
    assert(Zstd.loadFastDictDecompress(0, null.asInstanceOf[ZstdDictDecompress]) == -32)
  }

  "Zstd" should s"do not cause a segmentation fault in loadDictDecompress()" in {
    // Avoid:
    // 0 0x000000010185e7c8 AccessInternal::PostRuntimeDispatch<G1BarrierSet::AccessBarrier<548964ull, G1BarrierSet>, (AccessInternal::BarrierType)2, 548964ull>::oop_access_barrier(void*) + 8 in libjvm.dylib
    // 1 0x0000000101c17ca8 jni_GetPrimitiveArrayCritical + 340 in libjvm.dylib
    assert(Zstd.loadDictDecompress(0, null , 0) == -32)
  }

  "Zstd" should s"do not cause a segmentation fault in loadDictCompress()" in {
    // Avoid:
    // 0 0x000000010152a7c8 AccessInternal::PostRuntimeDispatch<G1BarrierSet::AccessBarrier<548964ull, G1BarrierSet>, (AccessInternal::BarrierType)2, 548964ull>::oop_access_barrier(void*) + 8 in libjvm.dylib
    // 1 0x00000001018e3ca8 jni_GetPrimitiveArrayCritical + 340 in libjvm.dylib
    assert(Zstd.loadDictCompress(0, null , 0) == -32)
  }

  "Zstd" should s"do not cause a segmentation fault in decompressedDirectByteBufferSize()" in {
    assert(Zstd.decompressedDirectByteBufferSize(null, 0, 0) == -1)
  }

  "Zstd" should s"do not cause a segmentation fault in getDirectByteBufferFrameContentSize()" in {
    assert(Zstd.getDirectByteBufferFrameContentSize(null, 0, 0) == -1)
  }

  "Zstd" should s"do not cause a segmentation fault in trainFromBuffer()" in {
    // Avoid:
    // 0 0x00000001039727c8 AccessInternal::PostRuntimeDispatch<G1BarrierSet::AccessBarrier<548964ull, G1BarrierSet>, (AccessInternal::BarrierType)2, 548964ull>::oop_access_barrier(void*) + 8 in libjvm.dylib
    // 1 0x0000000103d257c0 jni_GetArrayLength + 164 in libjvm.dylib
    assertThrows[NullPointerException] {
      Zstd.trainFromBuffer(Array.fill(11, 0)(0), null, false, 0)
    }
  }

  "ZstdDirectBufferCompressingStream" should s"do nothing on double close but throw on writing on closed stream" in {
    val os  = ByteBuffer.allocateDirect(100)
    val zos = new ZstdDirectBufferCompressingStream(os, 1)
    zos.close()
    zos.close()
    assertThrows[IOException] {
      zos.compress(ByteBuffer.allocateDirect(3))
    }
  }

  for (level <- levels)
    "ZstdOutputStream" should s"produce the same compressed file as zstd binary at level $level" in {
      val file = new File("src/test/resources/xml")
      val length = file.length.toInt
      val fis  = new FileInputStream(file)
      val buff = Array.fill[Byte](length)(0)
      var pos  = 0
      while( pos < length) {
        pos += fis.read(buff, pos, length - pos)
      }

      val os  = new ByteArrayOutputStream(Zstd.compressBound(file.length).toInt)
      val zos = new ZstdOutputStream(os, level)
      zos.write(buff(0).toInt)
      zos.write(buff, 1, length - 1)
      zos.close()

      val compressed = os.toByteArray.toSeq
      val zst = Source.fromFile(s"src/test/resources/xml-$level.zst")(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

     if (zst != compressed) {
        sys.error(s"Failed original ${zst.length} != ${compressed.length} result")
      }
    }

  for (level <- levels)
    "ZstdDirectBufferCompressingStream" should s"produce the same compressed file as zstd binary at level $level" in {
      val file = new File("src/test/resources/xml")
      val length = file.length.toInt
      val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
      val target = ByteBuffer.allocateDirect(Zstd.compressBound(length).toInt)

      val zos = new ZstdDirectBufferCompressingStream(target, level)
      zos.compress(channel.map(MapMode.READ_ONLY, 0, length));
      zos.close()
      channel.close()

      target.flip()

      val compressed = new Array[Byte](target.limit())
      target.get(compressed)
      val zst = Source.fromFile(s"src/test/resources/xml-$level.zst")(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

      if (zst != compressed.toSeq) {
        sys.error(s"Failed original ${zst.length} != ${compressed.length} result")
      }
    }

  for (level <- levels)
    "ZstdDirectBufferCompressingStream" should s" even when writing one byte at a time produce the same compressed file as zstd binary at level $level" in {
      val file = new File("src/test/resources/xml")
      val length = file.length.toInt
      val channel = FileChannel.open(file.toPath, StandardOpenOption.READ)
      val target = ByteBuffer.allocateDirect(Zstd.compressBound(length).toInt)

      val zos = new ZstdDirectBufferCompressingStream(ByteBuffer.allocateDirect(1), level) {
        override protected def flushBuffer(toFlush: ByteBuffer): ByteBuffer = {
          toFlush.flip()
          target.put(toFlush)
          toFlush.clear()
          return toFlush
        }

      }
      val source = channel.map(MapMode.READ_ONLY, 0, length)
      while (source.hasRemaining) {
        zos.compress(source);
      }
      zos.close()
      channel.close()

      target.flip()

      val compressed = new Array[Byte](target.limit())
      target.get(compressed)
      val zst = Source.fromFile(s"src/test/resources/xml-$level.zst")(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

      if (zst != compressed.toSeq) {
        sys.error(s"Failed original ${zst.length} != ${compressed.length} result")
      }
    }


  "ZstdInputStream.read() of empty frame" should "return -1" in {
    val compressed = Zstd.compress(Array.empty[Byte])
    val zis = new ZstdInputStream(new ByteArrayInputStream(compressed))
    assert(zis.read == -1)
  }

  "ZstdInputStream.read(buf, offset, len) of empty frame" should "return -1" in {
    val compressed = Zstd.compress(Array.empty[Byte])
    val zis = new ZstdInputStream(new ByteArrayInputStream(compressed))
    val buf = new Array[Byte](100)
    assert(zis.read(buf, 0, 1) == -1)
  }

  "ZstdInputStream" should "handle underlying stream returning 0 then -1 mid-frame (truncated)" in {
    val input = "foo".getBytes("UTF-8")
    val compressed = Zstd.compress(input)

    class TruncatedZeroThenEofInputStream(data: Array[Byte]) extends InputStream {
      private var pos = 0
      private var zeroReturned = false
      private val splitPoint = data.length / 2  // Only return first half of data

      override def read(): Int = throw new UnsupportedOperationException()

      override def read(b: Array[Byte], off: Int, len: Int): Int = {
        if (pos < splitPoint) {
          val toRead = Math.min(len, splitPoint - pos)
          System.arraycopy(data, pos, b, off, toRead)
          pos += toRead
          toRead
        } else if (!zeroReturned) {
          zeroReturned = true
          0
        } else {
          -1
        }
      }

      override def available(): Int = {
        if (pos < splitPoint) splitPoint - pos
        else if (!zeroReturned) 1  // Indicate data might be available to trigger read
        else 0
      }
    }

    val is = new TruncatedZeroThenEofInputStream(compressed)
    val zis = new ZstdInputStream(is)
    val output = new Array[Byte](input.length)

    assertThrows[ZstdIOException] {
      var totalRead = 0
      var bytesRead = 0
      while ({ bytesRead = zis.read(output, totalRead, output.length - totalRead); bytesRead != -1 && totalRead < output.length }) {
        totalRead += bytesRead
      }
    }
    zis.close()
  }

  it should "handle underlying stream returning 0 then data then -1 mid-frame" in {
    val input = "foo".getBytes("UTF-8")
    val compressed = Zstd.compress(input)

    class ZeroMidFrameInputStream(data: Array[Byte]) extends InputStream {
      private var pos = 0
      private var zeroReturned = false
      private val splitPoint = data.length / 2

      override def read(): Int = throw new UnsupportedOperationException()

      override def read(b: Array[Byte], off: Int, len: Int): Int = {
        if (pos < splitPoint) {
          val toRead = Math.min(len, splitPoint - pos)
          System.arraycopy(data, pos, b, off, toRead)
          pos += toRead
          toRead
        } else if (!zeroReturned) {
          zeroReturned = true
          0
        } else if (pos < data.length) {
          val toRead = Math.min(len, data.length - pos)
          System.arraycopy(data, pos, b, off, toRead)
          pos += toRead
          toRead
        } else {
          -1
        }
      }

      override def available(): Int = {
        if (pos < splitPoint) splitPoint - pos
        else if (!zeroReturned) 1
        else if (pos < data.length) data.length - pos
        else 0
      }
    }

    val is = new ZeroMidFrameInputStream(compressed)
    val zis = new ZstdInputStream(is)
    val output = new Array[Byte](input.length)
    var totalRead = 0
    var bytesRead = 0
    while ({ bytesRead = zis.read(output, totalRead, output.length - totalRead); bytesRead != -1 && totalRead < output.length }) {
      totalRead += bytesRead
    }
    zis.close()

    assert(totalRead == input.length)
    assert(output.toSeq == input.toSeq)
  }

  it should "handle underlying stream returning 0 then -1 at frame boundary" in {
    val input = "foo".getBytes("UTF-8")
    val compressed = Zstd.compress(input)

    class ZeroThenEofInputStream(data: Array[Byte]) extends InputStream {
      private var pos = 0
      private var returnedZero = false

      override def read(): Int = throw new UnsupportedOperationException()

      override def read(b: Array[Byte], off: Int, len: Int): Int = {
        if (pos < data.length) {
          val toRead = Math.min(len, data.length - pos)
          System.arraycopy(data, pos, b, off, toRead)
          pos += toRead
          toRead
        } else if (!returnedZero) {
          returnedZero = true
          0
        } else {
          -1
        }
      }

      override def available(): Int = {
        if (pos < data.length) data.length - pos
        else if (!returnedZero) 1  // Indicate data might be available to trigger read
        else 0
      }
    }

    val is = new ZeroThenEofInputStream(compressed)
    val zis = new ZstdInputStream(is)
    val output = new Array[Byte](input.length)
    var totalRead = 0
    var bytesRead = 0
    while ({ bytesRead = zis.read(output, totalRead, output.length - totalRead); bytesRead != -1 && totalRead < output.length }) {
      totalRead += bytesRead
    }

    val extraRead = zis.read(output, 0, 1)

    zis.close()

    assert(totalRead == input.length)
    assert(output.toSeq == input.toSeq)
    assert(extraRead == -1, "Expected -1 (EOF) when reading after frame is complete")
  }

  it should "fail on a truncated frame that starts in the same read as the end of the previous frame" in {
    val first = Zstd.compress("foo".getBytes("UTF-8"))
    val input = new Array[Byte](1000)
    new scala.util.Random(42).nextBytes(input)
    val second = Zstd.compress(input)
    // A single read of the underlying stream returns the end of the first frame and the start of the second.
    val truncated = first ++ second.take(second.length / 2)

    val zis = new ZstdInputStream(new ByteArrayInputStream(truncated))
    val output = new Array[Byte](3 + input.length)
    assertThrows[ZstdIOException] {
      var totalRead = 0
      var bytesRead = 0
      while ({ bytesRead = zis.read(output, totalRead, output.length - totalRead); bytesRead != -1 && totalRead < output.length }) {
        totalRead += bytesRead
      }
    }
    zis.close()
  }

  it should "fail on such a truncated frame once continuous mode ends" in {
    val first = Zstd.compress("foo".getBytes("UTF-8"))
    val input = new Array[Byte](1000)
    new scala.util.Random(42).nextBytes(input)
    val second = Zstd.compress(input)
    val truncated = first ++ second.take(second.length / 2)

    val zis = new ZstdInputStream(new ByteArrayInputStream(truncated))
    zis.setContinuous(true)
    val output = new Array[Byte](3 + input.length)
    var totalRead = 0
    var bytesRead = 0
    while (zis.available() > 0 && { bytesRead = zis.read(output, totalRead, output.length - totalRead); bytesRead > 0 }) {
      totalRead += bytesRead
    }
    zis.setContinuous(false)
    assertThrows[ZstdIOException] {
      zis.read()
    }
    zis.close()
  }

  it should "read two frames from a single read of the underlying stream" in {
    val first = Zstd.compress("foo".getBytes("UTF-8"))
    val input = new Array[Byte](1000)
    new scala.util.Random(42).nextBytes(input)
    val second = Zstd.compress(input)

    val zis = new ZstdInputStream(new ByteArrayInputStream(first ++ second))
    val output = new Array[Byte](3 + input.length)
    var totalRead = 0
    var bytesRead = 0
    while ({ bytesRead = zis.read(output, totalRead, output.length - totalRead); bytesRead != -1 && totalRead < output.length }) {
      totalRead += bytesRead
    }
    val extraRead = zis.read()
    zis.close()

    assert(totalRead == output.length)
    assert(output.toSeq == ("foo".getBytes("UTF-8") ++ input).toSeq)
    assert(extraRead == -1)
  }

  "RecyclingBufferPool" should "recycle buffers" in {
    val pool = RecyclingBufferPool.INSTANCE
    val largeBuf1 = pool.get(10)
    val largeBuf2 = pool.get(10)
    val largeBuf3 = pool.get(10)
    pool.release(largeBuf1)
    pool.release(largeBuf2)
    val largeBuf4 = pool.get(10)
    val largeBuf5 = pool.get(10)
    val largeBuf6 = pool.get(10)
    assert(!largeBuf1.eq(largeBuf2))
    assert(!largeBuf1.eq(largeBuf3))
    assert(!largeBuf2.eq(largeBuf3))
    assert(largeBuf4.eq(largeBuf1))
    assert(largeBuf5.eq(largeBuf2))
    assert(!largeBuf6.eq(largeBuf3))
    assert(!largeBuf6.eq(largeBuf4))
    assert(!largeBuf6.eq(largeBuf5))
    assert(largeBuf6.hasArray)
    assert(largeBuf6.arrayOffset == 0)
    assert(largeBuf6.capacity >= 10)
    assert(largeBuf6.array.length >= 10)
  }

  "Zstd" should "validate when ByteBuffers from the BufferPool" in {
    val directPoolLatch = new CountDownLatch(1)
    val directPool = new BufferPool {
      override def get(capacity: Int): ByteBuffer = {
        ByteBuffer.allocateDirect(capacity)
      }

      override def release(buffer: ByteBuffer): Unit = {
        directPoolLatch.countDown();
      }
    }
    assertThrows[IllegalArgumentException] {
      Zstd.getArrayBackedBuffer(directPool, 10)
    }
    directPoolLatch.await();

    val badBufferPoolLatch = new CountDownLatch(1)
    val badBufferPool = new BufferPool {
      override def get(capacity: Int): ByteBuffer = {
        var buffer = ByteBuffer.allocate(capacity);
        // hasRemaining will be false()
        buffer.position(capacity);
        buffer
      }

      override def release(buffer: ByteBuffer): Unit = {
        badBufferPoolLatch.countDown();
      }
    }
    assertThrows[IllegalArgumentException] {
      Zstd.getArrayBackedBuffer(badBufferPool, 10)
    }
    badBufferPoolLatch.await();
  }

  "streaming compression and decompression" should "roundtrip" in {
    Using.Manager { use =>
      val cctx = use(new ZstdCompressCtx())
      val dctx = use(new ZstdDecompressCtx())
      forAll { input: Array[Byte] =>
        {
          val size        = input.length
          val inputBuffer = ByteBuffer.allocateDirect(size)
          inputBuffer.put(input)
          inputBuffer.flip()
          cctx.reset()
          cctx.setPledgedSrcSize(size)
          val compressedBuffer = ByteBuffer.allocateDirect(Zstd.compressBound(size).toInt)
          while (inputBuffer.hasRemaining) {
            compressedBuffer.limit(compressedBuffer.position() + 1)
            cctx.compressByteBufferStream(compressedBuffer, inputBuffer, EndDirective.CONTINUE)
          }

          var frameProgression = cctx.getFrameProgression()
          assert(frameProgression.getIngested() == size)
          assert(frameProgression.getFlushed() == compressedBuffer.position())

          compressedBuffer.limit(compressedBuffer.capacity())
          val done = cctx.compressByteBufferStream(compressedBuffer, inputBuffer, EndDirective.END)
          assert(done)

          frameProgression = cctx.getFrameProgression()
          assert(frameProgression.getConsumed() == size)

          compressedBuffer.flip()
          val decompressedBuffer = ByteBuffer.allocateDirect(size)
          dctx.reset()
          while (compressedBuffer.hasRemaining) {
            if (decompressedBuffer.limit() < decompressedBuffer.position()) {
              decompressedBuffer.limit(compressedBuffer.position() + 1)
            }
            dctx.decompressDirectByteBufferStream(decompressedBuffer, compressedBuffer)
          }

          inputBuffer.rewind()
          compressedBuffer.rewind()
          decompressedBuffer.flip()

          val comparison = inputBuffer.compareTo(decompressedBuffer)
          assert(comparison == 0 && Zstd.decompressedSize(compressedBuffer) == size && Zstd.getFrameContentSize(compressedBuffer) == size && Zstd.findFrameCompressedSize(compressedBuffer) == (compressedBuffer.limit() - compressedBuffer.position()))
        }
      }
    }.get
  }

  Seq(
    (false, true, "a heap source and direct destination"),
    (true, false, "a direct source and heap destination"),
    (false, false, "heap source and destination")
  ).foreach { case (sourceDirect, destinationDirect, description) =>
    it should s"roundtrip with $description" in {
      Using.Manager { use =>
        val cctx = use(new ZstdCompressCtx())
        val dctx = use(new ZstdDecompressCtx())
        forAll { input: Array[Byte] =>
          {
            val size = input.length
            val sourceStorage = if (sourceDirect) ByteBuffer.allocateDirect(size + 16) else ByteBuffer.allocate(size + 16)
            sourceStorage.position(5)
            val writableInput = sourceStorage.slice()
            writableInput.position(3)
            writableInput.put(input)
            val sourceLimit = writableInput.position()
            val sourceStart = 3
            writableInput.position(sourceStart)
            val inputBuffer = if (sourceDirect) writableInput.asReadOnlyBuffer() else writableInput

            cctx.reset()
            cctx.setPledgedSrcSize(size)
            val compressedCapacity = Zstd.compressBound(size).toInt + 16
            val compressedStorage = if (destinationDirect)
              ByteBuffer.allocateDirect(compressedCapacity)
            else
              ByteBuffer.allocate(compressedCapacity)
            compressedStorage.position(5)
            val compressedBuffer = compressedStorage.slice()
            compressedBuffer.position(4)
            val compressedStart = compressedBuffer.position()

            inputBuffer.limit(sourceStart + size / 2)
            while (inputBuffer.hasRemaining) {
              compressedBuffer.limit(compressedBuffer.position() + 1)
              cctx.compressByteBufferStream(compressedBuffer, inputBuffer, EndDirective.CONTINUE)
            }

            if (size > 1) {
              compressedBuffer.limit(compressedBuffer.capacity())
              assert(cctx.compressByteBufferStream(compressedBuffer, inputBuffer, EndDirective.FLUSH))
            }

            inputBuffer.limit(sourceLimit)
            while (inputBuffer.hasRemaining) {
              compressedBuffer.limit(compressedBuffer.position() + 1)
              cctx.compressByteBufferStream(compressedBuffer, inputBuffer, EndDirective.CONTINUE)
            }

            compressedBuffer.limit(compressedBuffer.capacity())
            assert(cctx.compressByteBufferStream(compressedBuffer, inputBuffer, EndDirective.END))
            assert(inputBuffer.position() == sourceLimit)

            val compressedEnd = compressedBuffer.position()
            val compressed = new Array[Byte](compressedEnd - compressedStart)
            compressedBuffer.position(compressedStart)
            compressedBuffer.limit(compressedEnd)
            compressedBuffer.get(compressed)
            val compressedFrame = ByteBuffer.allocateDirect(compressed.length)
            compressedFrame.put(compressed)
            compressedFrame.flip()

            val decompressedBuffer = ByteBuffer.allocateDirect(size)
            dctx.reset()
            while (compressedFrame.hasRemaining) {
              dctx.decompressDirectByteBufferStream(decompressedBuffer, compressedFrame)
            }

            val decompressed = new Array[Byte](size)
            decompressedBuffer.flip()
            decompressedBuffer.get(decompressed)
            assert(decompressed.toSeq == input.toSeq)
          }
        }
      }.get
    }
  }

  "streaming compression with ByteBuffers" should "reject unsupported buffers" in {
    Using.Manager { use =>
      val cctx = use(new ZstdCompressCtx())
      assertThrows[IllegalArgumentException] {
        cctx.compressByteBufferStream(ByteBuffer.allocate(64).asReadOnlyBuffer(), ByteBuffer.allocate(1), EndDirective.CONTINUE)
      }
      assertThrows[IllegalArgumentException] {
        cctx.compressByteBufferStream(ByteBuffer.allocateDirect(64).asReadOnlyBuffer(), ByteBuffer.allocate(1), EndDirective.CONTINUE)
      }
      assertThrows[IllegalArgumentException] {
        cctx.compressByteBufferStream(ByteBuffer.allocateDirect(64), ByteBuffer.allocate(1).asReadOnlyBuffer(), EndDirective.CONTINUE)
      }
    }.get
  }

  it should "report a zstd error code when a direct buffer is required but not given" in {
    Using.Manager { use =>
      val cctx = use(new ZstdCompressCtx())
      // Trigger two known errors to verify updateStreamPositions decodes native results
      // into the expected exception codes and messages. The codes must be decoded before
      // masking and must stay negative to match the JNI implementation.
      val dstError = intercept[ZstdException] {
        cctx.compressDirectByteBufferStream(ByteBuffer.allocate(64), ByteBuffer.allocateDirect(16), EndDirective.END)
      }
      assert(dstError.getErrorCode() == -Zstd.errDstSizeTooSmall())
      assert(dstError.getMessage().contains("Destination buffer is too small"))

      val srcError = intercept[ZstdException] {
        cctx.compressDirectByteBufferStream(ByteBuffer.allocateDirect(64), ByteBuffer.allocate(16), EndDirective.END)
      }
      assert(srcError.getErrorCode() == -Zstd.errSrcSizeWrong())
      assert(srcError.getMessage().contains("Src size is incorrect"))
    }.get
  }

  "streaming decompression with ByteBuffers" should "report a zstd error code when a direct buffer is required but not given" in {
    Using.Manager { use =>
      val dctx = use(new ZstdDecompressCtx())
      // Trigger two known errors to verify decompressDirectByteBufferStream decodes native
      // results into the expected exception codes and messages. The codes must be decoded
      // before masking and must stay negative to match the JNI implementation.
      val dstError = intercept[ZstdException] {
        dctx.decompressDirectByteBufferStream(ByteBuffer.allocate(64), ByteBuffer.allocateDirect(16))
      }
      assert(dstError.getErrorCode() == -Zstd.errDstSizeTooSmall())
      assert(dstError.getMessage().contains("Destination buffer is too small"))

      val srcError = intercept[ZstdException] {
        dctx.decompressDirectByteBufferStream(ByteBuffer.allocateDirect(64), ByteBuffer.allocate(16))
      }
      assert(srcError.getErrorCode() == -Zstd.errSrcSizeWrong())
      assert(srcError.getMessage().contains("Src size is incorrect"))
    }.get
  }

  it should "reject unsupported buffers" in {
    Using.Manager { use =>
      val dctx = use(new ZstdDecompressCtx())
      assertThrows[IllegalArgumentException] {
        dctx.decompressByteBufferStream(ByteBuffer.allocate(64).asReadOnlyBuffer(), ByteBuffer.allocate(1))
      }
      assertThrows[IllegalArgumentException] {
        dctx.decompressByteBufferStream(ByteBuffer.allocateDirect(64).asReadOnlyBuffer(), ByteBuffer.allocate(1))
      }
      assertThrows[IllegalArgumentException] {
        dctx.decompressByteBufferStream(ByteBuffer.allocateDirect(64), ByteBuffer.allocate(1).asReadOnlyBuffer())
      }
    }.get
  }

  Seq(
    (true, true, "direct source and destination"),
    (false, true, "a heap source and direct destination"),
    (true, false, "a direct source and heap destination"),
    (false, false, "heap source and destination")
  ).foreach { case (sourceDirect, destinationDirect, description) =>
    it should s"decompress with $description" in {
      Using.Manager { use =>
        val dctx = use(new ZstdDecompressCtx())
        forAll { input: Array[Byte] =>
          {
            val size = input.length
            val compressed = Zstd.compress(input)

            // Slice the storage so that heap buffers have a non-zero array offset,
            // and start each buffer at a non-zero position.
            val sourceStorage = if (sourceDirect)
              ByteBuffer.allocateDirect(compressed.length + 16)
            else
              ByteBuffer.allocate(compressed.length + 16)
            sourceStorage.position(5)
            val writableSource = sourceStorage.slice()
            writableSource.position(3)
            writableSource.put(compressed)
            val sourceLimit = writableSource.position()
            val sourceStart = 3
            writableSource.position(sourceStart)
            val compressedBuffer = if (sourceDirect) writableSource.asReadOnlyBuffer() else writableSource

            val destinationStorage = if (destinationDirect)
              ByteBuffer.allocateDirect(size + 16)
            else
              ByteBuffer.allocate(size + 16)
            destinationStorage.position(5)
            val decompressedBuffer = destinationStorage.slice()
            decompressedBuffer.position(4)
            val destinationStart = decompressedBuffer.position()

            dctx.reset()
            // Feed the frame in two halves and drain one output byte at a time to
            // exercise partial progress on both sides.
            compressedBuffer.limit(sourceStart + compressed.length / 2)
            var done = false
            while (compressedBuffer.hasRemaining) {
              decompressedBuffer.limit(math.min(decompressedBuffer.position() + 1, destinationStart + size))
              done = dctx.decompressByteBufferStream(decompressedBuffer, compressedBuffer)
            }
            compressedBuffer.limit(sourceLimit)
            decompressedBuffer.limit(destinationStart + size)
            while (!done) {
              done = dctx.decompressByteBufferStream(decompressedBuffer, compressedBuffer)
            }
            assert(compressedBuffer.position() == sourceLimit)
            assert(decompressedBuffer.position() == destinationStart + size)

            val decompressed = new Array[Byte](size)
            decompressedBuffer.position(destinationStart)
            decompressedBuffer.get(decompressed)
            assert(decompressed.toSeq == input.toSeq)
          }
        }
      }.get
    }
  }

  // A buffer of the given kind holding bytes(from until to), sliced so that a heap
  // buffer has a non-zero array offset and positioned at a non-zero offset.
  private def streamBuffer(direct: Boolean, bytes: Array[Byte], from: Int, to: Int): ByteBuffer = {
    val storage = if (direct) ByteBuffer.allocateDirect(to - from + 8) else ByteBuffer.allocate(to - from + 8)
    storage.position(3)
    val buffer = storage.slice()
    buffer.position(2)
    buffer.put(bytes, from, to - from)
    buffer.limit(buffer.position())
    buffer.position(2)
    buffer
  }

  private def emptyStreamBuffer(direct: Boolean, size: Int): ByteBuffer = {
    val storage = if (direct) ByteBuffer.allocateDirect(size + 8) else ByteBuffer.allocate(size + 8)
    storage.position(3)
    val buffer = storage.slice()
    buffer.position(2)
    buffer.limit(2 + size)
    buffer
  }

  Seq(
    (true, true, "direct source and destination"),
    (false, true, "a heap source and direct destination"),
    (true, false, "a direct source and heap destination"),
    (false, false, "heap source and destination")
  ).foreach { case (sourceDirect, destinationDirect, description) =>
    it should s"report an unknown frame with $description" in {
      Using.Manager { use =>
        val dctx = use(new ZstdDecompressCtx())
        val garbage = "this is not a zstd frame".getBytes(Charset.forName("UTF-8"))
        val src = streamBuffer(sourceDirect, garbage, 0, garbage.length)
        val dst = emptyStreamBuffer(destinationDirect, 64)
        val error = intercept[ZstdException] {
          dctx.decompressByteBufferStream(dst, src)
        }
        assert(error.getErrorCode() == -Zstd.errPrefixUnknown())
        assert(error.getMessage().contains("Unknown frame descriptor"))
      }.get
    }

    it should s"report a wrong checksum with $description and recover after reset" in {
      Using.Manager { use =>
        val cctx = use(new ZstdCompressCtx())
        val dctx = use(new ZstdDecompressCtx())
        val input = Array.tabulate[Byte](10000)(i => (i % 251).toByte)
        cctx.setChecksum(true)
        val compressed = cctx.compress(input)
        val corrupted = compressed.clone()
        // The frame ends with the 4-byte content checksum.
        corrupted(corrupted.length - 1) = (corrupted(corrupted.length - 1) ^ 0xFF).toByte

        val error = intercept[ZstdException] {
          val src = streamBuffer(sourceDirect, corrupted, 0, corrupted.length)
          val dst = emptyStreamBuffer(destinationDirect, input.length)
          var done = false
          var calls = 0
          while (!done) {
            done = dctx.decompressByteBufferStream(dst, src)
            calls += 1
            assert(calls < 100, "no progress decompressing the corrupted frame")
          }
        }
        assert(error.getErrorCode() == -Zstd.errChecksumWrong())

        // The context is usable again once reset.
        dctx.reset()
        val src = streamBuffer(sourceDirect, compressed, 0, compressed.length)
        val dst = emptyStreamBuffer(destinationDirect, input.length)
        var done = false
        var calls = 0
        while (!done) {
          done = dctx.decompressByteBufferStream(dst, src)
          calls += 1
          assert(calls < 100, "no progress decompressing the intact frame")
        }
        val decompressed = new Array[Byte](input.length)
        dst.position(2)
        dst.get(decompressed)
        assert(decompressed.toSeq == input.toSeq)
      }.get
    }
  }

  it should "decompress one frame while switching between heap and direct buffers" in {
    Using.Manager { use =>
      val dctx = use(new ZstdDecompressCtx())
      forAll { input: Array[Byte] =>
        {
          val compressed = Zstd.compress(input)
          val output = new ByteArrayOutputStream()
          dctx.reset()
          // Small chunks so every call sees a different source and destination
          // buffer, cycling through all four kind combinations.
          var srcPos = 0
          var calls = 0
          var done = false
          while (!done) {
            val chunkEnd = math.min(srcPos + 7, compressed.length)
            val src = streamBuffer(calls % 2 == 0, compressed, srcPos, chunkEnd)
            val srcStart = src.position()
            val dst = emptyStreamBuffer((calls / 2) % 2 == 0, 5)
            val dstStart = dst.position()
            done = dctx.decompressByteBufferStream(dst, src)
            srcPos += src.position() - srcStart
            val produced = new Array[Byte](dst.position() - dstStart)
            dst.position(dstStart)
            dst.get(produced)
            output.write(produced)
            calls += 1
            assert(calls <= 10 * (compressed.length + input.length) + 100, "no progress decompressing")
          }
          assert(srcPos == compressed.length)
          assert(output.toByteArray.toSeq == input.toSeq)
        }
      }
    }.get
  }

  "magicless frames" should "be magicless and roundtrip" in {
    Using.Manager { use =>
      val cctx = use(new ZstdCompressCtx())
      val dctx = use(new ZstdDecompressCtx())
      forAll { input: Array[Byte] =>
        {
          cctx.reset()
          val compressedMagic = cctx.compress(input)
          cctx.setMagicless(true)
          val compressedMagicless = cctx.compress(input)
          assert(compressedMagicless.length == (compressedMagic.length - 4))
          assert(input.length == Zstd.decompressedSize(compressedMagicless, 0, compressedMagicless.length, true))
          assert(input.length == Zstd.getFrameContentSize(compressedMagicless, 0, compressedMagicless.length, true))
          // Note: Zstd.findFrameCompressedSize incompatible with magicless format

          dctx.reset()
          dctx.setMagicless(true)
          val decompressed = dctx.decompress(compressedMagicless, input.length)
          assert(input.toSeq == decompressed.toSeq)
        }
      }
    }.get
  }

  "ZstdDecompressCtx.setLongMax" should "reject frames whose window exceeds the limit" in {
    Using.Manager { use =>
      val input = Array.tabulate[Byte](1 << 16)(i => (i % 251).toByte)
      // Feeding the input before ending the frame leaves its size unknown,
      // so the full window is kept in the frame header
      val cctx = use(new ZstdCompressCtx())
      cctx.setLong(24)
      val src = ByteBuffer.allocateDirect(input.length)
      src.put(input)
      src.flip()
      val compressed = ByteBuffer.allocateDirect(Zstd.compressBound(input.length).toInt)
      cctx.compressByteBufferStream(compressed, src, EndDirective.CONTINUE)
      assert(!src.hasRemaining)
      assert(cctx.compressByteBufferStream(compressed, src, EndDirective.END))
      compressed.flip()

      def decompress(dctx: ZstdDecompressCtx): Array[Byte] = {
        val in = compressed.duplicate()
        val out = ByteBuffer.allocateDirect(input.length)
        while (!dctx.decompressByteBufferStream(out, in)) {}
        out.flip()
        val result = new Array[Byte](out.remaining())
        out.get(result)
        result
      }

      val dctx = use(new ZstdDecompressCtx())
      dctx.setLongMax(23)
      assertThrows[ZstdException] {
        decompress(dctx)
      }

      dctx.reset()
      dctx.setLongMax(24)
      assert(decompress(dctx).toSeq == input.toSeq)

      assertThrows[ZstdException] {
        dctx.setLongMax(Zstd.windowLogMax() + 1)
      }
    }.get
  }

  "magicless frames" should "report their content size from a direct buffer at an offset" in {
    Using.Manager { use =>
      val cctx = use(new ZstdCompressCtx())
      cctx.setMagicless(true)
      forAll { input: Array[Byte] =>
        {
          val compressed = cctx.compress(input)
          val offset = 7
          val direct = ByteBuffer.allocateDirect(offset + compressed.length)
          direct.position(offset)
          direct.put(compressed)
          assert(input.length == Zstd.getDirectByteBufferFrameContentSize(direct, offset, compressed.length, true))
          // position/limit are ignored and left untouched
          assert(direct.position() == offset + compressed.length)

          val heap = ByteBuffer.allocate(offset + compressed.length)
          assert(Zstd.getDirectByteBufferFrameContentSize(heap, offset, compressed.length, true) == -1)
        }
      }
    }.get
  }

  "advanced compression api" should "produce the same file as binary zstd" in {
    Using.Manager { use =>
      val file = new File("src/test/resources/xml")
      val length = file.length.toInt
      val fis  = new FileInputStream(file)
      val buff = Array.fill[Byte](length)(0)
      var pos  = 0
      while( pos < length) {
        pos += fis.read(buff, pos, length - pos)
      }

      val os  = new ByteArrayOutputStream(Zstd.compressBound(file.length).toInt)
      val zos = new ZstdOutputStream(os)
      zos.setWindowLog(23)
      zos.setSearchLog(4)
      zos.setTargetLength(32)
      zos.setMinMatch(7)
      zos.setStrategy(7)
      zos.setHashLog(16)
      zos.setChainLog(15)

      zos.write(buff(0).toInt)
      zos.write(buff, 1, length - 1)
      zos.close()

      val compressed = os.toByteArray.toSeq
      val zst = Source.fromFile(s"src/test/resources/xml-advanced.zst")(Codec.ISO8859).map{char => char.toByte}.to(WrappedArray)

     if (zst != compressed) {
        sys.error(s"Failed original ${zst.length} != ${compressed.length} result")
      }
    }
  }.get

  "ZstdInputStreamNoFinalizer.resetSession" should "decompress a second stream after reset" in {
    val input1 = "hello world".getBytes("UTF-8")
    val input2 = "goodbye world".getBytes("UTF-8")
    val compressed1 = Zstd.compress(input1)
    val compressed2 = Zstd.compress(input2)

    val zis = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(compressed1))

    // decompress first stream
    val output1 = new Array[Byte](input1.length)
    var total = 0
    while (total < input1.length) {
      val read = zis.read(output1, total, input1.length - total)
      assert(read != -1, "unexpected EOF on first stream")
      total += read
    }
    assert(input1.toSeq == output1.toSeq)

    // reset and decompress second stream
    zis.resetSession(new ByteArrayInputStream(compressed2))
    val output2 = new Array[Byte](input2.length)
    total = 0
    while (total < input2.length) {
      val read = zis.read(output2, total, input2.length - total)
      assert(read != -1, "unexpected EOF on second stream")
      total += read
    }
    assert(input2.toSeq == output2.toSeq)

    zis.close()
  }

  "ZstdInputStream.resetSession" should "decompress a second stream after reset" in {
    val input1 = "hello world".getBytes("UTF-8")
    val input2 = "goodbye world".getBytes("UTF-8")
    val compressed1 = Zstd.compress(input1)
    val compressed2 = Zstd.compress(input2)

    val zis = new ZstdInputStream(new ByteArrayInputStream(compressed1))

    // decompress first stream
    val output1 = new Array[Byte](input1.length)
    var total = 0
    while (total < input1.length) {
      val read = zis.read(output1, total, input1.length - total)
      assert(read != -1, "unexpected EOF on first stream")
      total += read
    }
    assert(input1.toSeq == output1.toSeq)

    // reset and decompress second stream
    zis.resetSession(new ByteArrayInputStream(compressed2))
    val output2 = new Array[Byte](input2.length)
    total = 0
    while (total < input2.length) {
      val read = zis.read(output2, total, input2.length - total)
      assert(read != -1, "unexpected EOF on second stream")
      total += read
    }
    assert(input2.toSeq == output2.toSeq)

    zis.close()
  }

  it should "decompress correctly after resetting mid-stream" in {
    val input1 = "abcdefghij" * 100
    val input2 = "klmnopqrst" * 100
    val compressed1 = Zstd.compress(input1.getBytes("UTF-8"))
    val compressed2 = Zstd.compress(input2.getBytes("UTF-8"))

    val zis = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(compressed1))

    // partially read first stream
    val partial = new Array[Byte](10)
    zis.read(partial, 0, 10)

    // reset without finishing the first stream
    zis.resetSession(new ByteArrayInputStream(compressed2))
    val expected2 = input2.getBytes("UTF-8")
    val output2 = new Array[Byte](expected2.length)
    var total = 0
    while (total < expected2.length) {
      val read = zis.read(output2, total, expected2.length - total)
      assert(read != -1, "unexpected EOF")
      total += read
    }
    assert(expected2.toSeq == output2.toSeq)

    zis.close()
  }

  it should "release the cached destination when resetting the FFM stream" in {
    val streamClass = classOf[ZstdInputStreamNoFinalizer]
    val arrayField = streamClass.getDeclaredFields.find(_.getName == "lastDstArray")
      .getOrElse(cancel("The JNI implementation does not cache destination arrays"))
    val segmentField = streamClass.getDeclaredField("lastDstSegment")
    arrayField.setAccessible(true)
    segmentField.setAccessible(true)

    val input1 = "hello world".getBytes("UTF-8")
    val input2 = "goodbye world".getBytes("UTF-8")
    val expected = input1 ++ input2
    val originalInput = new ByteArrayInputStream(Zstd.compress(input1))
    val nextInput = new ByteArrayInputStream(Zstd.compress(input1) ++ Zstd.compress(input2))

    Using.resource(new ZstdInputStreamNoFinalizer(originalInput)) { zis =>
      val destination = new Array[Byte](4 * 1024 * 1024)
      assert(zis.read(destination, 0, 1) == 1)
      assert(destination(0) == input1(0))
      val destinationCached = arrayField.get(zis) eq destination
      assert(destinationCached, "the read should cache the entire destination array")
      assert(segmentField.get(zis) != null)

      assert(zis.resetSession(nextInput) eq originalInput)
      val destinationReleased = arrayField.get(zis) == null
      val segmentReleased = segmentField.get(zis) == null
      assert(destinationReleased, "resetSession retained the previous destination array")
      assert(segmentReleased, "resetSession retained the previous destination segment")

      val output = new Array[Byte](expected.length)
      assert(zis.read(output, 0, 1) == 1)
      val cachedSegment = segmentField.get(zis)
      assert(cachedSegment != null)
      new DataInputStream(zis).readFully(output, 1, expected.length - 2)
      assert(arrayField.get(zis) eq output)
      assert(segmentField.get(zis) eq cachedSegment)
      assert(zis.read(output, expected.length - 1, 1) == 1)
      assert(output.toSeq == expected.toSeq)
      assert(arrayField.get(zis) == null)
      assert(segmentField.get(zis) == null)
      assert(zis.read() == -1)
      assert(arrayField.get(zis) == null)
      assert(segmentField.get(zis) == null)
    }
  }

  it should "throw IOException when reset is called on a closed stream" in {
    val compressed = Zstd.compress("test".getBytes("UTF-8"))
    val zis = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(compressed))
    zis.close()
    assertThrows[IOException] {
      zis.resetSession(new ByteArrayInputStream(compressed))
    }
  }

  it should "allow multiple consecutive resets" in {
    val inputs = (1 to 5).map(i => s"stream number $i" * 50)
    val compressed = inputs.map(s => Zstd.compress(s.getBytes("UTF-8")))

    val zis = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(compressed.head))

    for ((comp, orig) <- compressed.zip(inputs)) {
      zis.resetSession(new ByteArrayInputStream(comp))
      val expected = orig.getBytes("UTF-8")
      val output = new Array[Byte](expected.length)
      var total = 0
      while (total < expected.length) {
        val read = zis.read(output, total, expected.length - total)
        assert(read != -1, "unexpected EOF")
        total += read
      }
      assert(expected.toSeq == output.toSeq)
    }

    zis.close()
  }
}
