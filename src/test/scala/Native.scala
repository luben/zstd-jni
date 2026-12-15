package com.github.luben.zstd.util

import org.scalatest.flatspec.AnyFlatSpec

import java.io.{ByteArrayOutputStream, File, FileOutputStream}
import java.net.URLClassLoader
import java.util.jar.{JarEntry, JarOutputStream}
import scala.util.{Random, Using}

class NativeSpec extends AnyFlatSpec {

  "Native" should "keep reading a resource from a jar whose other class loader gets closed" in {
    val lib = new Array[Byte](256 * 1024)
    new Random(42).nextBytes(lib)
    val jar = File.createTempFile("zstd-jni-native", ".jar")
    Using.resource(new JarOutputStream(new FileOutputStream(jar))) { out =>
      out.putNextEntry(new JarEntry("lib.so"))
      out.write(lib)
      out.closeEntry()
    }

    // The JDK shares the JarFile only with URL caching on, and ScalaTest's Runner (testFromJar)
    // turns it off for the whole JVM.
    val defaults = jar.toURI.toURL.openConnection()
    val useCaches = defaults.getDefaultUseCaches
    defaults.setDefaultUseCaches(true)
    // Another class loader of the same jar. Having handed out a stream from it, it closes the
    // JarFile that the JDK caches for the jar when it is closed itself.
    val other = new URLClassLoader(Array(jar.toURI.toURL), null)
    val read = new ByteArrayOutputStream()
    try {
      other.getResourceAsStream("lib.so").close()
      Using.resource(Native.openStream(other.getResource("lib.so"))) { in =>
        val buf = new Array[Byte](4096)
        var n = in.read(buf)
        other.close()
        while (n != -1) {
          read.write(buf, 0, n)
          n = in.read(buf)
        }
      }
    } finally {
      other.close()
      defaults.setDefaultUseCaches(useCaches)
      jar.delete()
    }
    assert(read.toByteArray.sameElements(lib))
  }
}
