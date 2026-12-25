package com.github.luben.zstd

import org.scalatest.flatspec.AnyFlatSpec

import java.io._
import java.nio._
import java.util.concurrent.atomic.AtomicInteger
import scala.io._
import scala.util.Using

class ZstdDictSpec extends AnyFlatSpec {

  def source = Source.fromFile("src/test/resources/xml")(Codec.ISO8859).map{_.toByte}

  def train(legacy: Boolean, sampleSize: Int): Array[Byte] = {
    val src = source.sliding(1024, 1024).take(sampleSize).map(_.toArray)
    val trainer = new ZstdDictTrainer(1024 * sampleSize, 32 * sampleSize)
    for (sample <- src) {
      trainer.addSample(sample)
    }
    val dict = trainer.trainSamples(legacy)
    assert(Zstd.getDictIdFromDict(dict) != 0)
    dict
  }

  def wrapInDirectByteBuffer(array: Array[Byte]): ByteBuffer = {
    //use a slightly oversized buffer and a nonzero offset to test we use the position/limit too
    val bb = ByteBuffer.allocateDirect(array.length + 13)
    bb.position(7)
    bb.put(array)
    bb.limit(bb.position())
    bb.position(7)
    bb
  }

  "Zstd" should "report error when failing to make a dict" in {
    val src = source.sliding(28, 28).take(4).map(_.toArray)
    val trainer = new ZstdDictTrainer(1024 * 1024, 32 * 1024)
    for (sample <- src) {
      trainer.addSample(sample)
    }
    intercept[com.github.luben.zstd.ZstdException] {
      trainer.trainSamples(false)
    }
  }

  for (legacy <- List(true, false)) {
    "Zstd" should s"train dictionaries for the requested compression level with legacy $legacy" in {
      val samples = source.sliding(1024, 1024).take(1024).map(_.toArray).toArray
      val flat = ByteBuffer.allocateDirect(samples.map(_.length).sum)
      samples.foreach(flat.put)
      def heap(level: Option[Int]): Array[Byte] = {
        val dict = new Array[Byte](32 * 1024)
        val size = level.fold(Zstd.trainFromBuffer(samples, dict, legacy))(Zstd.trainFromBuffer(samples, dict, legacy, _))
        assert(!Zstd.isError(size))
        dict.take(size.toInt)
      }
      def direct(level: Int): Array[Byte] = {
        val dict = ByteBuffer.allocateDirect(32 * 1024)
        val size = Zstd.trainFromBufferDirect(flat, samples.map(_.length), dict, legacy, level)
        assert(!Zstd.isError(size))
        val out = new Array[Byte](size.toInt)
        dict.get(out)
        out
      }
      val default = heap(None)
      // Training is deterministic (the dictID is a content hash), so dictionaries compare exactly.
      assert(heap(Some(0)).toSeq == default.toSeq)
      assert(direct(0).toSeq == default.toSeq)
      assert(heap(Some(19)).toSeq == direct(19).toSeq)
      assert(heap(Some(19)).toSeq != default.toSeq)
    }
  }

  val input = source.toArray
  val legacyS = List(true, false)
  val levels = List(1)
  for {
       legacy <- legacyS
       dict = train(legacy, 1024)
       dict2 = train(legacy, 512)
       dictInDirectByteBuffer = wrapInDirectByteBuffer(dict)
       level <- levels
  } {

    "Zstd" should s"round-trip compression/decompression with dict at level $level with legacy $legacy" in {
      val compressed = Zstd.compressUsingDict(input, dict, level)
      val decompressed = Zstd.decompress(compressed, dict, input.length)
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"round-trip compression/decompression ByteBuffers with dict at level $level with legacy $legacy" in {
      val size = input.length
      val inBuf = ByteBuffer.allocateDirect(size)
      inBuf.put(input)
      inBuf.flip()
      val compressed = ByteBuffer.allocateDirect(Zstd.compressBound(size).toInt);
      Zstd.compress(compressed, inBuf, dict, level)
      compressed.flip()
      val decompressed = ByteBuffer.allocateDirect(size)
      Zstd.decompress(decompressed, compressed, dict)
      decompressed.flip()
      val out = new Array[Byte](decompressed.remaining)
      decompressed.get(out)
      assert(input.toSeq == out.toSeq)
    }

    it should s"round-trip compression/decompression with fast dict at level $level with legacy $legacy" in {
      val size = input.length
      val cdict = new ZstdDictCompress(dict, level)
      val compressed = Zstd.compress(input, cdict)
      cdict.close
      val ddict = new ZstdDictDecompress(dict)
      val decompressed = Zstd.decompress(compressed, ddict, size)
      ddict.close
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"round-trip compression/decompression in place with fast dict at level $level with legacy $legacy" in {
      val size = input.length
      val cdict = new ZstdDictCompress(dict, level)
      val compressed = new Array[Byte](size)
      val compressed_size = Zstd.compress(compressed, input, cdict)
      cdict.close
      val ddict = new ZstdDictDecompress(dict)
      val decompressed = new Array[Byte](size)
      Zstd.decompressFastDict(decompressed, 0, compressed, 0, compressed_size.toInt, ddict)
      ddict.close
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"round-trip compression/decompression ByteBuffers with fast dict at level $level with byReference $legacy" in {
      val byReference = legacy // Reuse the variance flag here.
      val size = input.length
      val inBuf = ByteBuffer.allocateDirect(size)
      inBuf.put(input)
      inBuf.flip()
      val cdict = new ZstdDictCompress(dictInDirectByteBuffer, level, byReference)
      val compressed = ByteBuffer.allocateDirect(Zstd.compressBound(size).toInt);
      Zstd.compress(compressed, inBuf, cdict)
      compressed.flip()
      cdict.close
      val ddict = new ZstdDictDecompress(dictInDirectByteBuffer, byReference)
      val decompressed = ByteBuffer.allocateDirect(size)
      Zstd.decompress(decompressed, compressed, ddict)
      decompressed.flip()
      ddict.close
      val out = new Array[Byte](decompressed.remaining)
      decompressed.get(out)
      assert(Zstd.getDictIdFromFrameBuffer(compressed) == Zstd.getDictIdFromDictDirect(dictInDirectByteBuffer))
      assert(input.toSeq == out.toSeq)
    }

    it should s"round-trip compression/decompression with byte[]/fast dict at level $level with legacy $legacy" in {
      val size = input.length
      val compressed = Zstd.compressUsingDict(input, dict, level)
      val ddict = new ZstdDictDecompress(dict)
      val decompressed = Zstd.decompress(compressed, ddict, size)
      ddict.close
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"round-trip compression/decompression with fast/byte[] dict at level $level with legacy $legacy" in {
      val size = input.length
      val cdict = new ZstdDictCompress(dict, 0, dict.size, level)
      val compressed = Zstd.compress(input, cdict)
      cdict.close
      val decompressed = Zstd.decompress(compressed, dict, size)
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"compress with a byte[] and decompress with a ByteBuffer using byte[] dict $level with legacy $legacy" in {
      val size = input.length
      val compressed = Zstd.compressUsingDict(input, dict, level)
      val compressedBuffer = ByteBuffer.allocateDirect(compressed.size)
      compressedBuffer.put(compressed)
      compressedBuffer.limit(compressedBuffer.position())
      compressedBuffer.flip()

      val decompressedBuffer = Zstd.decompress(compressedBuffer, dict, size)
      val decompressed = new Array[Byte](size)
      decompressedBuffer.get(decompressed)
      assert(Zstd.getDictIdFromFrameBuffer(compressedBuffer) == Zstd.getDictIdFromDict(dict))
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"compress with a byte[] and decompress with a ByteBuffer using fast dict $level with legacy $legacy" in {
      val size = input.length
      val cdict = new ZstdDictCompress(dict, 0, dict.size, level)
      val compressed = Zstd.compress(input, cdict)
      val compressedBuffer = ByteBuffer.allocateDirect(compressed.size)
      compressedBuffer.put(compressed)
      compressedBuffer.flip()
      cdict.close

      val ddict = new ZstdDictDecompress(dict)
      val decompressedBuffer = Zstd.decompress(compressedBuffer, ddict, size)
      val decompressed = new Array[Byte](size)
      decompressedBuffer.get(decompressed)
      ddict.close
      assert(Zstd.getDictIdFromFrameBuffer(compressedBuffer) == Zstd.getDictIdFromDict(dict))
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"compress with a ByteBuffer and decompress with a byte[] using fast dict $level with legacy $legacy" in {
      val size = input.length
      val cdict = new ZstdDictCompress(dict, 0, dict.size, level)
      val inputBuffer = ByteBuffer.allocateDirect(size)
      inputBuffer.put(input)
      inputBuffer.flip()
      val compressedBuffer: ByteBuffer = Zstd.compress(inputBuffer, cdict)
      val compressed = new Array[Byte](compressedBuffer.limit() - compressedBuffer.position())
      compressedBuffer.get(compressed)
      cdict.close
      val ddict = new ZstdDictDecompress(dict)
      val decompressed = Zstd.decompress(compressed, ddict, size)
      ddict.close
      assert(Zstd.getDictIdFromFrameBuffer(compressedBuffer) == Zstd.getDictIdFromDict(dict))
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"compress with a ByteBuffer and decompress with a byte[] using byte[] dict $level with legacy $legacy" in {
      val size = input.length
      val cdict = new ZstdDictCompress(dict, 0, dict.size, level)
      val inputBuffer = ByteBuffer.allocateDirect(size)
      inputBuffer.put(input)
      inputBuffer.flip()
      val compressedBuffer: ByteBuffer = Zstd.compress(inputBuffer, dict, level)
      val compressed = new Array[Byte](compressedBuffer.limit() - compressedBuffer.position())
      compressedBuffer.get(compressed)
      cdict.close
      val decompressed = Zstd.decompress(compressed, dict, size)
      assert(Zstd.getDictIdFromFrameBuffer(compressedBuffer) == Zstd.getDictIdFromDict(dict))
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"round-trip streaming compression/decompression with byte[] dict with legacy $legacy " in {
      val size  = input.length
      val os    = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
      val zos   = new ZstdOutputStream(os, 1)
      zos.setDict(dict)
      val block = 128 * 1024
      var ptr   = 0
      while (ptr < size) {
        val chunk = if (size - ptr > block) block else size - ptr
        zos.write(input, ptr, chunk)
        ptr += chunk
      }
      zos.flush
      zos.close
      val compressed = os.toByteArray
      // now decompress
      val is    = new ByteArrayInputStream(compressed)
      val zis   = new ZstdInputStream(is)
      zis.setDict(dict)
      val output= Array.fill[Byte](size)(0)
      ptr       = 0

      while (ptr < size) {
        val chunk = if (size - ptr > block) block else size - ptr
        zis.read(output, ptr, chunk)
        ptr += chunk
      }
      zis.close
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == output.toSeq)
    }

    it should s"round-trip streaming compression/decompression with fast dict with legacy $legacy " in {
      val size  = input.length
      val cdict = new ZstdDictCompress(dict, 0, dict.size, 1)
      val os    = new ByteArrayOutputStream(Zstd.compressBound(size.toLong).toInt)
      val zos   = new ZstdOutputStream(os, 1)
      zos.setDict(cdict)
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
      val ddict = new ZstdDictDecompress(dict)
      val is    = new ByteArrayInputStream(compressed)
      val zis   = new ZstdInputStream(is)
      zis.setDict(ddict)
      val output= Array.fill[Byte](size)(0)
      ptr       = 0

      while (ptr < size) {
        val chunk = if (size - ptr > block) block else size - ptr
        zis.read(output, ptr, chunk)
        ptr += chunk
      }
      zis.close
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(dict))
      assert(input.toSeq == output.toSeq)
    }

    it should s"round-trip streaming compression/decompression with multiple fast dicts with legacy $legacy " in {
      // given: compress using first one dictionary, then another
      val cdict = new ZstdDictCompress(dict, 0, dict.length, 1)
      val cdict2 = new ZstdDictCompress(dict2, 0, dict2.length, 1)

      val compressedWithDict1 = compressWithDict(cdict)
      val compressedWithDict2 = compressWithDict(cdict2)

      // when: decompress with the both dictionaries configured and multiple dict references enabled
      val ddict = new ZstdDictDecompress(dict)
      val ddict2 = new ZstdDictDecompress(dict2)

      val dicts = ddict::ddict2::Nil
      val uncompressed1 = uncompressWithMultipleDicts(compressedWithDict1, dicts)
      val uncompressed2 = uncompressWithMultipleDicts(compressedWithDict2, dicts)

      // then: both compressed inputs decompressed successfully
      assert(uncompressed1.toSeq == input.toSeq)
      assert(Zstd.getDictIdFromFrame(compressedWithDict1) == Zstd.getDictIdFromDict(dict))

      assert(uncompressed2.toSeq == input.toSeq)
      assert(Zstd.getDictIdFromFrame(compressedWithDict2) == Zstd.getDictIdFromDict(dict2))
    }

    it should s"round-trip streaming compression/decompression with multiple fast dicts with legacy $legacy and disabled multiple dict references" in {
      // given: compress using first one dictionary, then another
      val cdict = new ZstdDictCompress(dict, 0, dict.length, 1)
      val cdict2 = new ZstdDictCompress(dict2, 0, dict2.length, 1)

      val compressedWithDict1 = compressWithDict(cdict)
      val compressedWithDict2 = compressWithDict(cdict2)

      // when: decompress with the both dictionaries configured and multiple dict references disabled
      //       -> should be used only the second one
      val ddict = new ZstdDictDecompress(dict)
      val ddict2 = new ZstdDictDecompress(dict2)

      val dicts = ddict :: ddict2 :: Nil
      val uncompressed2 = uncompressWithMultipleDicts(compressedWithDict2, dicts, multipleDdicts = false)

      // then: decompression of compressed with the first dict should fail with dictionary mismatch,
      //       the second one should be decompressed successfully
      val caughtException = intercept[ZstdIOException] {
        uncompressWithMultipleDicts(compressedWithDict1, dicts, multipleDdicts = false)
      }
      assert(caughtException.getMessage == "Dictionary mismatch")

      assert(uncompressed2.toSeq == input.toSeq)
      assert(Zstd.getDictIdFromFrame(compressedWithDict2) == Zstd.getDictIdFromDict(dict2))
    }

    def compressWithDict(cdict: ZstdDictCompress): Array[Byte] = {
      val os = new ByteArrayOutputStream(Zstd.compressBound(input.length.toLong).toInt)
      Using(new ZstdOutputStream(os, 1)) { zos =>
        zos.setDict(cdict)
        zos.write(input)
      }
      os.toByteArray
    }

    def uncompressWithMultipleDicts(
      compressed: Array[Byte],
      dicts: List[ZstdDictDecompress],
      multipleDdicts: Boolean = true
    ): Array[Byte] = {
      Using.resources(
        new ZstdInputStream(new ByteArrayInputStream(compressed))
          .setRefMultipleDDicts(multipleDdicts),
        new ByteArrayOutputStream()
      ) { (zis, os) =>
        dicts.foreach(zis.setDict)

        zis.transferTo(os)
        os.toByteArray
      }
    }

    it should s"round-trip streaming ByteBuffer compression/decompression with byte[] dict with legacy $legacy" in {
      val size  = input.length
      val os    = ByteBuffer.allocateDirect(Zstd.compressBound(size.toLong).toInt)
      // compress
      val ib    = ByteBuffer.allocateDirect(size)
      ib.put(input)
      ib.flip

      val osw = new ZstdDirectBufferCompressingStream(os, 1)
      osw.setDict(dict)
      osw.compress(ib)
      osw.flush
      osw.close
      os.flip

      assert(Zstd.getDictIdFromFrameBuffer(os) == Zstd.getDictIdFromDict(dict))

      // now decompress
      val zis   = new ZstdDirectBufferDecompressingStream(os)
      zis.setDict(dict)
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
      assert(input.toSeq == output.toSeq)
    }

    it should s"round-trip streaming ByteBuffer compression/decompression with fast dict with legacy $legacy" in {
      val cdict = new ZstdDictCompress(dict, 0, dict.size, 1)
      val size  = input.length
      val os    = ByteBuffer.allocateDirect(Zstd.compressBound(size.toLong).toInt)

      // compress
      val ib    = ByteBuffer.allocateDirect(size)
      ib.put(input)
      ib.flip

      val osw = new ZstdDirectBufferCompressingStream(os, 1)
      osw.setDict(cdict)
      osw.compress(ib)
      osw.close
      os.flip

      assert(Zstd.getDictIdFromFrameBuffer(os) == Zstd.getDictIdFromDict(dict))

      // now decompress
      val zis   = new ZstdDirectBufferDecompressingStream(os)
      val ddict = new ZstdDictDecompress(dict)
      zis.setDict(ddict)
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
      assert(input.toSeq == output.toSeq)
    }
  }

  // RFC 9842 `dcz`: the dictionary is any earlier resource and must be loaded as raw
  // content, even when it happens to start with the dictionary magic number.
  val magicPrefixedDict: Array[Byte] = Array(0x37, 0xA4, 0x30, 0xEC).map(_.toByte) ++ input.take(16 * 1024)
  val plainRawDict: Array[Byte] = input.slice(1024, 17 * 1024)
  val trainedDict: Array[Byte] = train(false, 1024)

  def compressWith(dict: Array[Byte], useCDict: Boolean, byteBuffer: Boolean, byReference: Boolean,
                   tpe: ZstdDictContentType): Array[Byte] = {
    if (useCDict) {
      val cdict =
        if (byteBuffer) new ZstdDictCompress(wrapInDirectByteBuffer(dict), 3, byReference, tpe)
        else new ZstdDictCompress(dict, 3, tpe)
      try Zstd.compress(input, cdict) finally cdict.close()
    } else {
      Using.resource(new ZstdCompressCtx()) { ctx =>
        ctx.setLevel(3).loadDict(dict, tpe).compress(input)
      }
    }
  }

  def decompressWith(compressed: Array[Byte], dict: Array[Byte], useDDict: Boolean, byteBuffer: Boolean,
                     byReference: Boolean, tpe: ZstdDictContentType): Array[Byte] = {
    if (useDDict) {
      val ddict =
        if (byteBuffer) new ZstdDictDecompress(wrapInDirectByteBuffer(dict), byReference, tpe)
        else new ZstdDictDecompress(dict, tpe)
      try Zstd.decompress(compressed, ddict, input.length) finally ddict.close()
    } else {
      Using.resource(new ZstdDecompressCtx()) { ctx =>
        ctx.loadDict(dict, tpe).decompress(compressed, input.length)
      }
    }
  }

  "ZstdDictContentType.AUTO" should "reject a raw dictionary that starts with the magic number" in {
    intercept[IllegalStateException] { new ZstdDictCompress(magicPrefixedDict, 3) }
    intercept[IllegalStateException] { new ZstdDictDecompress(magicPrefixedDict) }
    intercept[IllegalStateException] { new ZstdDictCompress(magicPrefixedDict, 3, ZstdDictContentType.AUTO) }
    intercept[IllegalStateException] { new ZstdDictDecompress(magicPrefixedDict, ZstdDictContentType.AUTO) }
    Using.resource(new ZstdDecompressCtx()) { ctx =>
      intercept[ZstdException] { ctx.loadDict(magicPrefixedDict, ZstdDictContentType.AUTO) }
    }
  }

  for {
    useCDict <- List(false, true)
    useDDict <- List(false, true)
    byteBuffer <- List(false, true)
    byReference <- List(false, true)
    if byteBuffer || !byReference
  } {
    val desc = s"(cdict $useCDict, ddict $useDDict, byteBuffer $byteBuffer, byReference $byReference)"

    "ZstdDictContentType.RAW_CONTENT" should s"round-trip with a dictionary that starts with the magic number $desc" in {
      val compressed = compressWith(magicPrefixedDict, useCDict, byteBuffer, byReference, ZstdDictContentType.RAW_CONTENT)
      assert(Zstd.getDictIdFromFrame(compressed) == 0)
      // the dictionary is actually used: the input starts with its content
      intercept[ZstdException] { Zstd.decompress(compressed, input.length) }
      val decompressed = decompressWith(compressed, magicPrefixedDict, useDDict, byteBuffer, byReference,
        ZstdDictContentType.RAW_CONTENT)
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"load a full dictionary as raw content $desc" in {
      val compressed = compressWith(trainedDict, useCDict, byteBuffer, byReference, ZstdDictContentType.RAW_CONTENT)
      assert(Zstd.getDictIdFromFrame(compressed) == 0)
      val decompressed = decompressWith(compressed, trainedDict, useDDict, byteBuffer, byReference,
        ZstdDictContentType.RAW_CONTENT)
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"compress like AUTO when the dictionary does not start with the magic number $desc" in {
      val raw = compressWith(plainRawDict, useCDict, byteBuffer, byReference, ZstdDictContentType.RAW_CONTENT)
      val auto = compressWith(plainRawDict, useCDict, byteBuffer, byReference, ZstdDictContentType.AUTO)
      assert(raw.toSeq == auto.toSeq)
      val decompressed = decompressWith(raw, plainRawDict, useDDict, byteBuffer, byReference,
        ZstdDictContentType.RAW_CONTENT)
      assert(input.toSeq == decompressed.toSeq)
    }

    "ZstdDictContentType.FULL_DICT" should s"round-trip with a trained dictionary $desc" in {
      val compressed = compressWith(trainedDict, useCDict, byteBuffer, byReference, ZstdDictContentType.FULL_DICT)
      assert(Zstd.getDictIdFromFrame(compressed) == Zstd.getDictIdFromDict(trainedDict))
      assert(compressed.toSeq ==
        compressWith(trainedDict, useCDict, byteBuffer, byReference, ZstdDictContentType.AUTO).toSeq)
      val decompressed = decompressWith(compressed, trainedDict, useDDict, byteBuffer, byReference,
        ZstdDictContentType.FULL_DICT)
      assert(input.toSeq == decompressed.toSeq)
    }

    it should s"reject a dictionary that does not start with the magic number $desc" in {
      if (useCDict) {
        intercept[IllegalStateException] {
          compressWith(plainRawDict, useCDict, byteBuffer, byReference, ZstdDictContentType.FULL_DICT)
        }
      } else {
        // the compression context only checks the dictionary when it is first used
        intercept[ZstdException] {
          compressWith(plainRawDict, useCDict, byteBuffer, byReference, ZstdDictContentType.FULL_DICT)
        }
      }
      val compressed = compressWith(plainRawDict, true, false, false, ZstdDictContentType.RAW_CONTENT)
      if (useDDict) {
        intercept[IllegalStateException] {
          decompressWith(compressed, plainRawDict, useDDict, byteBuffer, byReference, ZstdDictContentType.FULL_DICT)
        }
      } else {
        intercept[ZstdException] {
          decompressWith(compressed, plainRawDict, useDDict, byteBuffer, byReference, ZstdDictContentType.FULL_DICT)
        }
      }
    }
  }

  "ZstdDictContentType" should "not accept null" in {
    intercept[NullPointerException] { new ZstdDictCompress(plainRawDict, 3, null: ZstdDictContentType) }
    intercept[NullPointerException] { new ZstdDictDecompress(plainRawDict, null: ZstdDictContentType) }
    Using.resource(new ZstdCompressCtx()) { ctx =>
      intercept[NullPointerException] { ctx.loadDict(plainRawDict, null: ZstdDictContentType) }
    }
    Using.resource(new ZstdDecompressCtx()) { ctx =>
      intercept[NullPointerException] { ctx.loadDict(plainRawDict, null: ZstdDictContentType) }
    }
  }

  // Only the META-INF/versions/9 copy of MemoryCleaner has a Cleaner, and only JDK 9+ loads it, from the jar.
  def assumeCleaner(): Unit =
    if (!classOf[MemoryCleaner].getDeclaredFields.exists(_.getType.getName == "java.lang.ref.Cleaner"))
      cancel("The base MemoryCleaner frees contexts only on close")

  def awaitCleaned(cleaned: => Boolean): Unit = {
    val deadline = System.nanoTime() + 10L * 1000 * 1000 * 1000
    while (!cleaned) {
      if (System.nanoTime() > deadline) fail("the dropped contexts were not cleaned")
      System.gc()
      Thread.sleep(10)
    }
  }

  // A dictionary cannot be closed while a context holds it.
  def closed(dict: Closeable): Boolean =
    try { dict.close(); true } catch { case _: IllegalStateException => false }

  "ZstdCompressCtx" should "release its dictionary when dropped without close" in {
    assumeCleaner()
    val cdict = new ZstdDictCompress(trainedDict, 3)
    for (_ <- 1 to 1000) new ZstdCompressCtx().loadDict(cdict)
    awaitCleaned(closed(cdict))
  }

  it should "free its sequence producer state once, whether closed or dropped" in {
    assumeCleaner()
    val freed = new AtomicInteger
    // A null function pointer leaves libzstd's own match finder in place.
    val producer = new SequenceProducer {
      def getFunctionPointer: Long = 0
      def createState: Long = 1
      def freeState(state: Long): Unit = freed.incrementAndGet()
    }
    for (i <- 1 to 1000) {
      val ctx = new ZstdCompressCtx().registerSequenceProducer(producer)
      if (i % 2 == 0) ctx.close()
    }
    awaitCleaned(freed.get == 1000)
    // One more GC: the cleaner must not free a closed context again.
    System.gc()
    Thread.sleep(100)
    assert(freed.get == 1000)
  }

  "ZstdDecompressCtx" should "release its dictionary when dropped without close" in {
    assumeCleaner()
    val ddict = new ZstdDictDecompress(trainedDict)
    for (_ <- 1 to 1000) new ZstdDecompressCtx().loadDict(ddict)
    awaitCleaned(closed(ddict))
  }
}
