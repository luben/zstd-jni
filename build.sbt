val nameValue = "zstd-jni"

name := nameValue

version := {
  scala.io.Source.fromFile("version").getLines.next
}

ThisBuild / versionScheme := Some("pvp")

scalaVersion := "2.13.12"

enablePlugins(JniPlugin, ModuleInfoPlugin)
// Without an explicit list the plugin also exports META-INF/versions/22, which breaks
// the module. Keep in sync with Export-Package below.
moduleInfo := com.sandinh.javamodule.moduleinfo.JpmsModule(
  "com.github.luben.zstd_jni", // moduleName
  openModule = false,
  exports = Set("com.github.luben.zstd", "com.github.luben.zstd.util"),
)

autoScalaLibrary := false

crossPaths := false

Test / logBuffered := false

Test / parallelExecution := false

libraryDependencies ++= Seq(
  "org.jetbrains" % "annotations" % "24.1.0" % "provided",
  "org.scalatest"  %% "scalatest"  % "3.2.17" % "test",
  "org.scalatestplus" %% "scalacheck-1-17" % "3.2.17.0" % "test"
)

javacOptions ++= Seq("--release", "8", "-Xlint:unchecked")

doc / javacOptions := Seq("--release", "8")

// fork := true

// Check at runtime for JNI errors when running tests
Test / javaOptions ++= Seq("-Xcheck:jni")

// sbt-jni configuration
jniLibraryName := "zstd-jni" + "-" + version.value

jniNativeClasses := Seq(
  "com.github.luben.zstd.Zstd",
  "com.github.luben.zstd.ZstdCompressCtx",
  "com.github.luben.zstd.ZstdDecompressCtx",
  "com.github.luben.zstd.ZstdDictCompress",
  "com.github.luben.zstd.ZstdDictDecompress",
  "com.github.luben.zstd.ZstdOutputStreamNoFinalizer",
  "com.github.luben.zstd.ZstdInputStreamNoFinalizer",
  "com.github.luben.zstd.ZstdDirectBufferDecompressingStreamNoFinalizer",
  "com.github.luben.zstd.ZstdDirectBufferCompressingStreamNoFinalizer",
  "com.github.luben.zstd.ZstdBufferDecompressingStreamNoFinalizer"
)

jniLibSuffix := (System.getProperty("os.name").toLowerCase match {
  case os if os startsWith "mac"    => "dylib"
  case os if os startsWith "darwin" => "dylib"
  case os if os startsWith "win"    => "dll"
  case _                            => "so"
})

jniNativeCompiler := Option(System.getenv("CC")).getOrElse("gcc")

val PWD = Option(System.getenv("PWD")).getOrElse("./")

jniUseCpp11 := false

jniCppExtensions := Seq("c", "S")

jniGccFlags ++= Seq(
  "-std=c99", "-Wundef", "-Wshadow", "-Wcast-align", "-Wstrict-prototypes", "-Wno-unused-variable",
  "-Wpointer-arith", "-DZSTD_MULTITHREAD=1", "-lpthread", "-flto"
)

// compilation on Windows with MSYS/gcc needs extra flags in order
// to produce correct DLLs, also it alway produces position independent
// code so let's remove the flag and silence a warning
jniGccFlags := (
  if (System.getProperty("os.name").toLowerCase startsWith "win") {
    // clang on ARM64, where MSYS2 only has the CLANGARM64 environment uses the
    // libzstd-jni.so.exported, on x86 we still use libzstd-jni.so.map
    val versionScript =
      if (jniNativeCompiler.value.contains("clang")) Seq("-exported_symbols_list", PWD + "/libzstd-jni.so.exported")
      else Seq("-Wl,--version-script=" + PWD + "/libzstd-jni.so.map")
    jniGccFlags.value.filterNot(_ == "-fPIC") ++
      Seq("-D_JNI_IMPLEMENTATION_", "-Wl,--kill-at",
        // Exports ZSTD_* and ZDICT_* for FFM's symbol lookups. jni_md.h's JNIEXPORT dllexport turns
        // ld's auto-export off, and on PE the version script can only filter, not add.
        "-DZSTD_DLL_EXPORT=1",
        "-static-libgcc") ++ versionScript
  }
  else if (System.getProperty("os.name").toLowerCase startsWith "mac") {
   // For intel, target the latest version that supported 32bit binaries
    val target = if (System.getProperty("os.arch") == "x86_64") {
      Seq("-target","x86_64-apple-macos10.14", "-mmacosx-version-min=10.14")
    } else {
      Seq("-target","arm64-apple-macos11",     "-mmacosx-version-min=11")
    }
    // MacOS uses clang that does not support the "-static-libgcc" and version scripts,
    // but visibility can be modified by `-exported_symbols_list`
    jniGccFlags.value ++ Seq("-exported_symbols_list", PWD + "/libzstd-jni.so.exported") ++ target
  } else
    // the default is compilation with GCC
    jniGccFlags.value ++ Seq(
        "-static-libgcc", "-Wl,--version-script=" + PWD + "/libzstd-jni.so.map", "-Wl,-Bsymbolic", "-Wl,-z,relro,-z,now")
  )

// Special case the jni platform header on windows (use the one from the repo)
// because the JDK provided one is not compatible with the standard compliant
// compilers but only with VisualStudio - our build uses MSYS/gcc
jniJreIncludes := {
  jniJdkHome.value.fold(Seq.empty[String]) { home =>
    val absHome = home.getAbsolutePath
    if (System.getProperty("os.name").toLowerCase startsWith "win") {
      Seq(s"include").map(file => s"-I$absHome/$file") ++
      Seq(s"""-I${sourceDirectory.value / "windows" / "include"}""")
    } else {
      val jniPlatformFolder  = System.getProperty("os.name").toLowerCase match {
        case os if os.startsWith("mac") => "darwin"
        case os                         => os
      }
      Seq(s"include", s"include/$jniPlatformFolder").map(file => s"-I$absHome/$file")
    }
  }
}

// Add the header files of Zstd to the include list
jniIncludes ++= Seq("-I" + jniNativeSources.value.toString,
                    "-I" + jniNativeSources.value.toString + "/common",
                    )

// Where to put the compiled binaries
jniBinPath := {
  val os = System.getProperty("os.name").toLowerCase.replace(' ','_') match {
    case os if os startsWith "win" => "win"
    case os if os startsWith "mac" => "darwin"
    case os                        => os
  }
  val arch = System.getProperty("os.arch")
  (Compile / target).value / "classes" / os / arch
}

// Do no generate C header files - we don't have use of them.
// There is also a compatibility problem - newer JDKs don't have `javah`
jniGenerateHeaders := false

// Generate a class with the version
Compile / sourceGenerators += Def.task {
  val file = (Compile / sourceManaged).value / "com" / "github" / "luben" / "zstd" / "util" / "ZstdVersion.java"
  IO.write(file, "package com.github.luben.zstd.util;\n\npublic class ZstdVersion {\n\tpublic static final String VERSION = \"" + version.value + "\";\n}\n" )
  Seq(file)
}

// Multi-Release dispatch is a jar feature, so `test` only ever runs the base classes: a
// directory root resolves com/github/luben/zstd/Foo.class, never the META-INF copy next
// to it. The jar is where the versioned classes get tested (`testFromJar`) and validated
// (`verifyMultiRelease`); compiling them here just fails a broken source locally.
// (Off `Test / test`, not `compile` - both tasks already depend on `Compile / compile`.)
Test / test := (Test / test).dependsOn(cleanerCompile, ffmCompile).value

// The versioned sources are not in unmanagedSourceDirectories - the base compile is
// `--release 8` and would reject java.lang.ref.Cleaner and java.lang.foreign - so the
// sources jar gets them here, under META-INF/versions to mirror the class layout and
// avoid colliding at the root.
Compile / packageSrc / mappings ++= Seq(cleanerRelease -> cleanerSourceDir.value, ffmRelease -> ffmSourceDir.value)
  .flatMap { case (release, dir) =>
    (dir ** "*.java").get.pair(Path.relativeTo(dir)).map { case (f, rel) =>
      f -> s"META-INF/versions/$release/${rel.replace(java.io.File.separatorChar, '/')}"
    }
  }

// Sonatype
import xerial.sbt.Sonatype.sonatypeCentralHost
ThisBuild / sonatypeCredentialHost := sonatypeCentralHost
publishTo := sonatypePublishToBundle.value

publishMavenStyle := true

Test / publishArtifact := false

pomIncludeRepository := { _ => false }

organization := "com.github.luben"

licenses := Seq("BSD 2-Clause License" -> url("https://opensource.org/licenses/BSD-2-Clause"))

description := "JNI bindings for Zstd native library that provides fast and high " +
                "compression lossless algorithm for Java and all JVM languages."

// Without this the JVM ignores META-INF/versions/ entirely and every runtime
// gets the JNI implementation from the jar root.
val multiReleaseAttribute =
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Multi-Release") -> "true")

Compile / packageBin / packageOptions ++= Seq(
  multiReleaseAttribute,
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bnd-LastModified") -> s"${java.lang.System.currentTimeMillis()}"),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-Name") -> "zstd-jni"),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-SymbolicName") -> "com.github.luben.zstd-jni"),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-Description") -> description.value),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-Vendor") -> organization.value),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-License") -> "https://opensource.org/licenses/BSD-2-Clause;description=BSD 2-Clause License"),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-Version") -> version.value.replace("-", ".")),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-ManifestVersion") -> "2"),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Bundle-NativeCode") ->
   s"""darwin/x86_64/libzstd-jni-${version.value}.dylib;osname=MacOS;osname=MacOSX;processor=x86_64,
      |darwin/aarch64/libzstd-jni-${version.value}.dylib;osname=MacOS;osname=MacOSX;processor=aarch64,
      |freebsd/amd64/libzstd-jni-${version.value}.so;osname=FreeBSD;processor=amd64,
      |freebsd/i386/libzstd-jni-${version.value}.so;osname=FreeBSD;processor=i386,
      |linux/aarch64/libzstd-jni-${version.value}.so;osname=Linux;processor=aarch64,
      |linux/amd64/libzstd-jni-${version.value}.so;osname=Linux;processor=amd64,
      |linux/arm/libzstd-jni-${version.value}.so;osname=Linux;processor=arm,
      |linux/i386/libzstd-jni-${version.value}.so;osname=Linux;processor=i386,
      |linux/loongarch64/libzstd-jni-${version.value}.so;osname=Linux;processor=loongarch64,
      |linux/ppc64/libzstd-jni-${version.value}.so;osname=Linux;processor=ppc64,
      |linux/ppc64le/libzstd-jni-${version.value}.so;osname=Linux;processor=ppc64le,
      |linux/riscv64/libzstd-jni-${version.value}.so;osname=Linux;processor=riscv64,
      |linux/s390x/libzstd-jni-${version.value}.so;osname=Linux;processor=s390x,
      |win/amd64/libzstd-jni-${version.value}.dll;osname=Win32;processor=amd64,
      |win/aarch64/libzstd-jni-${version.value}.dll;osname=Win32;processor=aarch64,
      |win/x86/libzstd-jni-${version.value}.dll;osname=Win32;processor=x86,
      |aix/ppc64/libzstd-jni-${version.value}.so;osname=AIX;processor=ppc64""".stripMargin.replace("\n", "")),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Export-Package") -> s"""com.github.luben.zstd;version="${version.value.replace("-", ".")}",com.github.luben.zstd.util;version="${version.value.replace("-", ".")}""""),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Import-Package") -> "org.osgi.framework;resolution:=optional"),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Private-Package") ->
    """darwin.aarch64,
      |darwin.x86_64,
      |freebsd.amd64,
      |freebsd.i386,
      |linux.aarch64,
      |linux.amd64,
      |linux.arm,
      |linux.i386,
      |linux.loongarch64,
      |linux.ppc64,
      |linux.ppc64le,
      |linux.riscv64,
      |linux.s390x,
      |win.aarch64,
      |win.amd64,
      |win.x86,
      |aix.ppc64""".stripMargin.replace("\n","")),
  Package.ManifestAttributes(new java.util.jar.Attributes.Name("Require-Capability") -> """osgi.ee;filter:="(&(osgi.ee=JavaSE)(version>=1.8))""""),
)

// publish the main jar as bundle
Compile / packageBin / artifact := {
  val prev: Artifact = (Compile / packageBin / artifact).value
  prev.withType("bundle")
}

pomExtra := (
  <url>https://github.com/luben/zstd-jni</url>
  <scm>
    <url>git@github.com:luben/zstd-jni.git</url>
    <connection>scm:git:git@github.com:luben/zstd-jni.git</connection>
  </scm>
  <developers>
    <developer>
      <id>karavelov</id>
      <name>Luben Karavelov</name>
      <email>karavelov@gmail.com</email>
      <organization>com.github.luben</organization>
      <organizationUrl>https://github.com/luben</organizationUrl>
    </developer>
  </developers>
)

// CycloneDX SBOM
// The jar has no runtime dependencies, but embeds the native zstd library,
// which is invisible to Maven-based tooling.
// Publishing an SBOM next to the jar lets consumers track it.
val cyclonedxBom = taskKey[File]("Generates a CycloneDX SBOM")
cyclonedxBom := {
  val header = IO.read(file("src/main/native/zstd.h"))
  def zstdMacro(name: String): String =
    s"(?m)^#define\\s+ZSTD_VERSION_$name\\s+(\\d+)".r.findFirstMatchIn(header)
      .getOrElse(sys.error(s"ZSTD_VERSION_$name not found in zstd.h")).group(1)
  val zstdVersion = Seq("MAJOR", "MINOR", "RELEASE").map(zstdMacro).mkString(".")
  val purl = s"pkg:maven/${organization.value}/${name.value}@${version.value}"
  val zstdPurl = s"pkg:github/meta/zstd@v$zstdVersion"
  val serialNumber = java.util.UUID.nameUUIDFromBytes(purl.getBytes("UTF-8"))
  // sjson-new ships with sbt: building an AST guarantees well-formed, correctly escaped JSON
  import sjsonnew.shaded.scalajson.ast.unsafe._
  def obj(fields: (String, JValue)*): JValue = JObject(fields.map { case (k, v) => JField(k, v) }.toArray)
  def arr(values: JValue*): JValue = JArray(values.toArray)
  def str(value: String): JValue = JString(value)
  val meta = obj("name" -> str("Meta Platforms, Inc."), "url" -> arr(str("https://github.com/meta")))
  val bom = obj(
    "$schema" -> str("http://cyclonedx.org/schema/bom-1.7.schema.json"),
    "bomFormat" -> str("CycloneDX"),
    "specVersion" -> str("1.7"),
    "serialNumber" -> str(s"urn:uuid:$serialNumber"),
    "version" -> JNumber(1),
    "metadata" -> obj(
      "component" -> obj(
        "type" -> str("library"),
        "bom-ref" -> str(purl),
        "group" -> str(organization.value),
        "name" -> str(name.value),
        "version" -> str(version.value),
        "description" -> str(description.value),
        "licenses" -> arr(obj("license" -> obj("id" -> str("BSD-2-Clause"), "acknowledgement" -> str("declared")))),
        "purl" -> str(purl),
        "externalReferences" -> arr(obj("type" -> str("vcs"), "url" -> str("https://github.com/luben/zstd-jni")))
      )
    ),
    "components" -> arr(
      obj(
        "type" -> str("library"),
        "bom-ref" -> str(zstdPurl),
        "supplier" -> meta,
        "manufacturer" -> meta,
        "name" -> str("Zstandard"),
        "version" -> str(zstdVersion),
        "description" -> str("Zstandard - Fast real-time compression algorithm (native library)"),
        "licenses" -> arr(obj("expression" -> str("BSD-3-Clause OR GPL-2.0-only"), "acknowledgement" -> str("concluded"))),
        "cpe" -> str(s"cpe:2.3:a:facebook:zstandard:$zstdVersion:*:*:*:*:*:*:*"),
        "purl" -> str(zstdPurl),
        "externalReferences" -> arr(obj("type" -> str("vcs"), "url" -> str("https://github.com/meta/zstd")))
      )
    ),
    "dependencies" -> arr(
      obj("ref" -> str(purl), "dependsOn" -> arr(str(zstdPurl))),
      obj("ref" -> str(zstdPurl), "dependsOn" -> arr())
    )
  )
  val out = target.value / s"${name.value}-${version.value}-cyclonedx.json"
  IO.write(out, sjsonnew.support.scalajson.unsafe.PrettyPrinter(bom))
  out
}
addArtifact(Artifact(nameValue, "json", "json", "cyclonedx"), cyclonedxBom)

// Jacoco coverage setting
jacocoReportSettings := JacocoReportSettings(
  "Jacoco Coverage Report",
  None,
  JacocoThresholds(),
  Seq(JacocoReportFormats.XML, JacocoReportFormats.HTML),
  "utf-8")

// Jacoco walks Compile/classDirectory as a directory tree, not a classpath entry, so it
// sees the META-INF/versions/<n> copies too, and two same-named classes in one
// CoverageBuilder fails with "Can't add different class with same name". Filters match the
// path relative to classDirectory with separators as dots. Right on the merits too: `sbt
// jacoco` exercises the JNI path, so those copies would only add 0%-covered duplicates.
val versionedClasses = "META-INF.versions.*"
jacocoExcludes := Seq(versionedClasses)
jacocoInstrumentationExcludes := Seq("module-info", versionedClasses)

// Android .aar
val aarTask = taskKey[File]("aar Task")
aarTask := {
  import scala.sys.process._
  val aarName = s"target/${nameValue}-${version.value}.aar";
  Process("./gradlew",  "assembleRelease" :: Nil).!
  (file("build/outputs/aar/zstd-jni-release.aar") #> file(aarName)).!
  file(aarName)
}
addArtifact(Artifact(nameValue, "aar", "aar"), aarTask)

// classified Jars
lazy val classes = Path.selectSubpaths(file("target/classes"), new io.SimpleFilter(name => name.endsWith(".class"))).toList

lazy val Linux_amd64 = config("linux_amd64").extend(Compile)
inConfig(Linux_amd64)(Defaults.compileSettings)
Linux_amd64 / packageBin / mappings := {
  (file(s"target/classes/linux/amd64/libzstd-jni-${version.value}.so"), s"linux/amd64/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_amd64"), Linux_amd64 / packageBin)

lazy val Linux_i386 = config("linux_i386").extend(Compile)
inConfig(Linux_i386)(Defaults.compileSettings)
Linux_i386 / packageBin / mappings := {
  (file(s"target/classes/linux/i386/libzstd-jni-${version.value}.so"), s"linux/i386/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_i386"), Linux_i386 / packageBin)

lazy val Linux_aarch64 = config("linux_aarch64").extend(Compile)
inConfig(Linux_aarch64)(Defaults.compileSettings)
Linux_aarch64 / packageBin / mappings := {
  (file(s"target/classes/linux/aarch64/libzstd-jni-${version.value}.so"), s"linux/aarch64/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_aarch64"), Linux_aarch64 / packageBin)

lazy val Linux_arm = config("linux_arm").extend(Compile)
inConfig(Linux_arm)(Defaults.compileSettings)
Linux_arm / packageBin / mappings := {
  (file(s"target/classes/linux/arm/libzstd-jni-${version.value}.so"), s"linux/arm/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_arm"), Linux_arm / packageBin)

lazy val Linux_ppc64le = config("linux_ppc64le").extend(Compile)
inConfig(Linux_ppc64le)(Defaults.compileSettings)
Linux_ppc64le / packageBin / mappings := {
  (file(s"target/classes/linux/ppc64le/libzstd-jni-${version.value}.so"), s"linux/ppc64le/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_ppc64le"), Linux_ppc64le / packageBin)

lazy val Linux_ppc64 = config("linux_ppc64").extend(Compile)
inConfig(Linux_ppc64)(Defaults.compileSettings)
Linux_ppc64 / packageBin / mappings := {
  (file(s"target/classes/linux/ppc64/libzstd-jni-${version.value}.so"), s"linux/ppc64/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_ppc64"), Linux_ppc64 / packageBin)

lazy val Linux_loongarch64 = config("linux_loongarch64").extend(Compile)
inConfig(Linux_loongarch64)(Defaults.compileSettings)
Linux_loongarch64 / packageBin / mappings := {
  (file(s"target/classes/linux/loongarch64/libzstd-jni-${version.value}.so"), s"linux/loongarch64/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_loongarch64"), Linux_loongarch64 / packageBin)

lazy val Linux_s390x = config("linux_s390x").extend(Compile)
inConfig(Linux_s390x)(Defaults.compileSettings)
Linux_s390x / packageBin / mappings := {
  (file(s"target/classes/linux/s390x/libzstd-jni-${version.value}.so"), s"linux/s390x/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_s390x"), Linux_s390x / packageBin)

lazy val Linux_riscv64 = config("linux_riscv64").extend(Compile)
inConfig(Linux_riscv64)(Defaults.compileSettings)
Linux_riscv64 / packageBin / mappings := {
  (file(s"target/classes/linux/riscv64/libzstd-jni-${version.value}.so"), s"linux/riscv64/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "linux_riscv64"), Linux_riscv64 / packageBin)

lazy val Aix_ppc64 = config("aix_ppc64").extend(Compile)
inConfig(Aix_ppc64)(Defaults.compileSettings)
Aix_ppc64 / packageBin / mappings := {
  (file(s"target/classes/aix/ppc64/libzstd-jni-${version.value}.so"), s"aix/ppc64/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "aix_ppc64"), Aix_ppc64 / packageBin)

lazy val Darwin_x86_64 = config("darwin_x86_64").extend(Compile)
inConfig(Darwin_x86_64)(Defaults.compileSettings)
Darwin_x86_64 / packageBin / mappings := {
  (file(s"target/classes/darwin/x86_64/libzstd-jni-${version.value}.dylib"), s"darwin/x86_64/libzstd-jni-${version.value}.dylib") :: classes
}
addArtifact(Artifact(nameValue, "darwin_x86_64"), Darwin_x86_64 / packageBin)

lazy val Darwin_aarch64 = config("darwin_aarch64").extend(Compile)
inConfig(Darwin_aarch64)(Defaults.compileSettings)
Darwin_aarch64 / packageBin / mappings := {
  (file(s"target/classes/darwin/aarch64/libzstd-jni-${version.value}.dylib"), s"darwin/aarch64/libzstd-jni-${version.value}.dylib") :: classes
}
addArtifact(Artifact(nameValue, "darwin_aarch64"), Darwin_aarch64 / packageBin)

lazy val FreeBSD_amd64 = config("freebsd_amd64").extend(Compile)
inConfig(FreeBSD_amd64)(Defaults.compileSettings)
FreeBSD_amd64 / packageBin / mappings := {
  (file(s"target/classes/freebsd/amd64/libzstd-jni-${version.value}.so"), s"freebsd/amd64/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "freebsd_amd64"), FreeBSD_amd64 / packageBin)

lazy val FreeBSD_i386 = config("freebsd_i386").extend(Compile)
inConfig(FreeBSD_i386)(Defaults.compileSettings)
FreeBSD_i386 / packageBin / mappings := {
  (file(s"target/classes/freebsd/i386/libzstd-jni-${version.value}.so"), s"freebsd/i386/libzstd-jni-${version.value}.so") :: classes
}
addArtifact(Artifact(nameValue, "freebsd_i386"), FreeBSD_i386 / packageBin)

lazy val Win_x86 = config("win_x86").extend(Compile)
inConfig(Win_x86)(Defaults.compileSettings)
Win_x86 / packageBin / mappings := {
  (file(s"target/classes/win/x86/libzstd-jni-${version.value}.dll"), s"win/x86/libzstd-jni-${version.value}.dll") :: classes
}
addArtifact(Artifact(nameValue, "win_x86"), Win_x86 / packageBin)

lazy val Win_amd64 = config("win_amd64").extend(Compile)
inConfig(Win_amd64)(Defaults.compileSettings)
Win_amd64 / packageBin / mappings := {
  (file(s"target/classes/win/amd64/libzstd-jni-${version.value}.dll"), s"win/amd64/libzstd-jni-${version.value}.dll") :: classes
}
addArtifact(Artifact(nameValue, "win_amd64"), Win_amd64 / packageBin)

lazy val Win_aarch64 = config("win_aarch64").extend(Compile)
inConfig(Win_aarch64)(Defaults.compileSettings)
Win_aarch64 / packageBin / mappings := {
  (file(s"target/classes/win/aarch64/libzstd-jni-${version.value}.dll"), s"win/aarch64/libzstd-jni-${version.value}.dll") :: classes
}
addArtifact(Artifact(nameValue, "win_aarch64"), Win_aarch64 / packageBin)

lazy val Cloud = config("cloud").extend(Compile)
inConfig(Cloud)(Defaults.compileSettings)
Cloud / packageBin / mappings := {
  (file(s"target/classes/linux/amd64/libzstd-jni-${version.value}.so"), s"linux/amd64/libzstd-jni-${version.value}.so") ::
  (file(s"target/classes/linux/aarch64/libzstd-jni-${version.value}.so"), s"linux/aarch64/libzstd-jni-${version.value}.so") ::
  (file(s"target/classes/darwin/aarch64/libzstd-jni-${version.value}.dylib"), s"darwin/aarch64/libzstd-jni-${version.value}.dylib") ::
  classes
}
addArtifact(Artifact(nameValue, "cloud"), Cloud / packageBin)

val classifiedConfigs = Seq(
  Linux_amd64, Linux_i386, Linux_aarch64, Linux_arm, Linux_ppc64le, Linux_ppc64,
  Linux_loongarch64, Linux_s390x, Linux_riscv64, Aix_ppc64,
  Darwin_x86_64, Darwin_aarch64, FreeBSD_amd64, FreeBSD_i386,
  Win_x86, Win_amd64, Win_aarch64, Cloud
)

// cleanerCompile (META-INF/versions/9) and ffmCompile (META-INF/versions/22) write into
// target/classes without going through `compile`. `mappings` is what reads that directory
// and, as a *sibling* of packageBin, is free to run first - and sbt drops a mapping whose
// source file is missing without a word, so the jar comes out quietly incomplete. Hence the
// edge on `mappings`, not `packageBin`. The classified configs need it too: their `classes`
// list is a lazy val snapshotting target/classes the first time any config forces it.
(Compile +: classifiedConfigs).flatMap(c => Seq(
  c / packageBin / mappings := (c / packageBin / mappings).dependsOn(cleanerCompile, ffmCompile).value,
  c / packageBin := {
    val jar = (c / packageBin).value
    val log = streams.value.log
    versionedReleases.foreach(verifyMultiRelease(jar, _, log))
    verifyModuleDescriptor(jar, log)
    jar
  }
)) ++
  // Each classified config gets its own packageOptions from Defaults.compileSettings, so it
  // never delegates to the Compile-scoped manifest above - Multi-Release goes on each one.
  classifiedConfigs.map(c => c / packageBin / packageOptions += multiReleaseAttribute)

// So CI can multi-release-check every published jar, not just the main one. Not
// `packagedArtifacts`, which would also run aarTask and need the Android SDK.
lazy val packageClassified = taskKey[Seq[File]]("Package every classified jar")
packageClassified := packageBin.all(
  ScopeFilter(configurations = inConfigurations(classifiedConfigs: _*))
).value

// =========== CLEANER SUPPORT ===========

// java.lang.ref.Cleaner is Java 9+, so MemoryCleaner has a do-nothing copy in the base and
// one built on Cleaner in META-INF/versions/9. Every JDK from 9 on loads the latter - 22+
// too, as versions/22 has no copy of it.
lazy val cleanerRelease = "9"

lazy val cleanerSourceDir = settingKey[File]("Source directory of the JDK 9+ (Cleaner) classes")
lazy val cleanerCompile   = taskKey[Seq[File]](s"Compile the Cleaner sources into META-INF/versions/$cleanerRelease")

cleanerSourceDir := (Compile / sourceDirectory).value / s"java$cleanerRelease"

cleanerCompile := {
  val baseClasses = (Compile / classDirectory).value
  val _           = (Compile / compile).value
  compileRelease(cleanerRelease, (cleanerSourceDir.value ** "*.java").get,
    (Compile / dependencyClasspath).value.files :+ baseClasses,
    baseClasses / "META-INF" / "versions" / cleanerRelease, streams.value.log)
}

lazy val versionedReleases = Seq(cleanerRelease, ffmRelease)

// =========== FFM API SUPPORT ===========

// Multi-Release JAR: on JDK 22+ the classes in META-INF/versions/22 win over their
// same-named copies in the jar root. 22 is where the FFM API was finalized (JEP 454);
// these sources compile with `--release 22`, the rest of the project with 8. `lazy` so
// settings above this line can read it - a strict forward reference is silently null.
lazy val ffmRelease = "22"

lazy val ffmSourceDir = settingKey[File]("Source directory of the JDK 22+ (FFM) implementation")
lazy val ffmClassDir  = settingKey[File]("Where the versioned classes are written, inside the jar content root")
lazy val ffmCompile   = taskKey[Seq[File]](s"Compile the FFM sources into META-INF/versions/$ffmRelease")

ffmSourceDir := (Compile / sourceDirectory).value / s"java$ffmRelease"

// Inside Compile/classDirectory because that directory *is* the jar content root, so
// the versioned classes need no extra mappings - as jniBinPath does for the .so. On a
// classpath they stay inert: a directory entry never resolves the META-INF copy.
ffmClassDir := (Compile / classDirectory).value / "META-INF" / "versions" / ffmRelease

ffmCompile := {
  val log     = streams.value.log
  val out     = ffmClassDir.value
  val sources = (ffmSourceDir.value ** "*.java").get
  // The FFM sources reference BufferPool, Zstd, ... so force the base compile first.
  val baseClasses = (Compile / classDirectory).value
  val _           = (Compile / compile).value
  // Hoisted: sbt evaluates task dependencies regardless of the branch taken.
  val depCp       = (Compile / dependencyClasspath).value.files

  if (sources.isEmpty) {
    IO.delete(out)
    Seq.empty[File]
  } else if (!scala.util.Properties.isJavaAtLeast(ffmRelease)) {
    // windows-x86 is the one job still on JDK 11 (JEP 479). Skipping keeps it green;
    // verifyMultiRelease makes a silently-empty versions/22 fail at package time.
    log.warn(s"JDK $ffmRelease+ is required for the FFM sources, but this is JDK " +
      s"${sys.props.getOrElse("java.version", "?")} - the jar will carry no " +
      s"META-INF/versions/$ffmRelease and every runtime will get the JNI classes.")
    IO.delete(out)
    Seq.empty[File]
  } else {
    compileRelease(ffmRelease, sources, depCp :+ baseClasses, out, log)
  }
}

// Builds everything testFromJar reads off disk, so that testFromJar itself needs no edge
// into the compile graph.
lazy val testFromJarSetup = taskKey[Unit]("Package the jar and compile the tests, ready for testFromJar")

// Runs the suite against the packaged jar, the only thing that exercises Multi-Release
// dispatch the way a consumer does: which implementation answers is decided by the feature
// version of the JVM passed in and by nothing else.
//
//   testFromJar <jdk22+>                                          -> FFM
//   testFromJar <jdk22+> -Djdk.util.jar.enableMultiRelease=false  -> JNI
//   testFromJar <jdk8-21>                                         -> JNI
//
// Same artifact every time, only the runtime differs. It forks its own JVM because sbt runs
// `Test / test` in-process, pinned to whatever JDK built the jar. Java home defaults to
// JAVA_HOME, then to the JDK running sbt.
//
// No edge into the compile graph on purpose: sbt caches per command, so a `dependsOn` on
// packageBin would rebuild libzstd (gcc+LTO) every run - testFromJarSetup does it once.
lazy val testFromJar = inputKey[Unit]("Run the test suite against the packaged jar under the given JDK")

// Test preparation can rebuild the native library in target/classes. Finish it
// before packaging reads that file: sibling .value dependencies run in parallel
// and can otherwise put a truncated, still-being-linked library into the jar.
// `products`, not `compile`, also copies the test resources into place.
testFromJarSetup := Def.sequential(Test / products, Compile / packageBin).value

testFromJar := {
  val log  = streams.value.log
  val args = sbt.complete.DefaultParsers.spaceDelimited("[java-home] [jvm-opts...]").parsed

  val jar         = (Compile / packageBin / artifactPath).value
  val testClasses = (Test / classDirectory).value
  if (!jar.isFile || (testClasses ** "*.class").get.isEmpty)
    sys.error(s"$jar or $testClasses is missing - run `sbt testFromJarSetup` first")
  versionedReleases.foreach(verifyMultiRelease(jar, _, log))

  // Dependency jars plus the test classes, no product directory: com.github.luben.zstd has to
  // come out of the jar. Not a filtered `fullClasspath` - under sbt-jacoco that hands back
  // target/jacoco/instrumented-classes, JNI classes in front of the jar again. The test classes
  // go on -cp as well as on scalatest's -R: from the runpath alone they land in a different
  // runtime package than the jar's copy and package-private calls throw IllegalAccessError.
  val entries = (testClasses +: (Test / externalDependencyClasspath).value.files).map(_.getCanonicalFile)

  // Nothing off target/ may shadow the zstd classes packaged in the jar - a class that wins over
  // the jar is loaded straight off the directory, so no Multi-Release dispatch happens and both
  // invocations end up testing the same implementation instead of one each.
  val shadowing = entries.filter(e => (e / "com" / "github" / "luben" / "zstd" / "Zstd.class").isFile)
  if (shadowing.nonEmpty)
    sys.error("these classpath entries would shadow the jar's own classes:\n" +
              shadowing.map("  " + _).mkString("\n"))

  // A leading non-flag argument is the java home.
  val (homeArg, jvmOpts) = args.toList match {
    case h :: rest if !h.startsWith("-") => (h, rest)
    case opts                            => (sys.env.getOrElse("JAVA_HOME", sys.props("java.home")), opts)
  }
  val javaHome = file(homeArg)
  val javaBin  = Seq("java", "java.exe").map(javaHome / "bin" / _).find(_.canExecute)
    .getOrElse(sys.error(s"no java executable under $javaHome"))
  val release  = featureVersion(javaBin)

  val cmd =
    javaBin.getPath ::
    // JEP 472: restricted methods warn on 24 and will be blocked later. Both implementations
    // need it - System.load for JNI, the downcalls for FFM - and JDKs below 22 reject it.
    (if (release >= 22) List("--enable-native-access=ALL-UNNAMED") else Nil) :::
    jvmOpts :::
    // The jar goes first; the base classes are already out of what follows.
    "-cp" :: (jar +: entries).map(_.getPath).mkString(java.io.File.pathSeparator) ::
    "org.scalatest.tools.Runner" :: "-R" :: testClasses.getPath :: "-o" :: Nil

  log.info(s"Running the suite on JDK $release against ${jar.getName}" +
           (if (jvmOpts.isEmpty) "" else jvmOpts.mkString(" with ", " ", "")))

  import scala.sys.process._
  val rc = Process(cmd).!
  if (rc != 0) sys.error(s"the suite failed on JDK $release (exit code $rc)")
}

// Asks the JVM itself rather than guessing from the path or from a release file.
def featureVersion(javaBin: File): Int = {
  import scala.sys.process._
  val out = new StringBuilder
  // -XshowSettings writes to stderr, so both streams go to the same buffer.
  val rc = Process(Seq(javaBin.getPath, "-XshowSettings:properties", "-version")) !
    ProcessLogger(line => out.append(line).append('\n'))
  if (rc != 0) sys.error(s"$javaBin exited $rc:\n$out")
  val value = out.toString.linesIterator.map(_.trim)
    .collectFirst { case l if l.startsWith("java.specification.version") => l.substring(l.indexOf('=') + 1).trim }
    .getOrElse(sys.error(s"no java.specification.version in the output of $javaBin:\n$out"))
  // "1.8" on 8, "11" / "25" from 9 onwards.
  if (value.startsWith("1.")) value.substring(2).toInt else value.toInt
}

def compileRelease(release: String, sources: Seq[File], classpath: Seq[File], out: File, log: Logger): Seq[File] = {
  IO.delete(out)
  IO.createDirectory(out)
  val args = Seq(
    "--release", release,
    "-Xlint:unchecked",
    "-classpath", classpath.mkString(java.io.File.pathSeparator),
    "-d", out.getAbsolutePath
  ) ++ sources.map(_.getAbsolutePath)
  log.info(s"Compiling ${sources.size} JDK $release sources to $out ...")
  val compiler = javax.tools.ToolProvider.getSystemJavaCompiler
  if (compiler == null) sys.error("No system Java compiler available (a JRE rather than a JDK?)")
  val err = new java.io.ByteArrayOutputStream
  val rc  = compiler.run(null, null, err, args: _*)
  val msg = err.toString("UTF-8")
  if (msg.nonEmpty) log.info(msg)
  if (rc != 0) sys.error(s"Compilation of the JDK $release sources failed (javac exit code $rc)")
  (out ** "*.class").get
}

// Three questions about the packaged jar, none of which a test run can answer - a jar
// with no versioned classes resolves to the base copies and passes every test green:
//
//   1. META-INF/versions/N is not empty               entries()
//   2. a JDK N loads those, not the jar-root copy     getJarEntry().getRealName()
//   3. their public API matches that jar-root copy    javap --multi-release 8 vs N
//
// Is the JDK's own resolution, manifest attribute included - the same question a
// consumer's class loader asks. Runs from packageBin, so every jar this build writes
// is checked, published or not.
def verifyMultiRelease(jar: File, release: String, log: Logger): Unit = {
  import scala.collection.JavaConverters._
  val prefix      = s"META-INF/versions/$release/"
  val baseRelease = "8"

  // Below its release a tier's compile skips and says so, so an empty jar is expected
  // rather than broken. Everything that publishes builds on a current JDK.
  if (!scala.util.Properties.isJavaAtLeast(release)) {
    log.warn(s"${jar.getName}: built on JDK ${sys.props.getOrElse("java.version", "?")}, " +
      s"so it carries no META-INF/versions/$release and every runtime will get the base classes.")
    return
  }

  val javap = java.util.spi.ToolProvider.findFirst("javap")
    .orElseThrow(() => new RuntimeException("javap tool not available"))

  // javap prints the type declaration first, then one line per public member: the
  // members are the API, the declaration says whether the type itself is public.
  // --multi-release picks which copy to read, so both come out of the same jar.
  def javapLines(release: String, fqcn: String): Seq[String] = {
    val buf = new java.io.StringWriter
    val pw  = new java.io.PrintWriter(buf)
    val rc  = javap.run(pw, pw, "-public", "--multi-release", release, "-cp", jar.getAbsolutePath, fqcn)
    pw.flush()
    if (rc != 0)
      sys.error(s"javap failed on $fqcn at release $release in ${jar.getName} (exit code $rc):\n$buf")
    buf.toString.linesIterator
      .map(_.trim)
      .filter(_.nonEmpty)
      .filterNot(_.startsWith("Compiled from"))
      .toSeq
  }

  // `native` is normalised away - dropping it is precisely what this port does, and
  // not a binary-compatibility change. Sorting compares the set of members, not
  // their declaration order.
  def api(release: String, fqcn: String): Seq[String] =
    javapLines(release, fqcn).map(_.replace("native ", "")).sorted

  def fqcnOf(entry: String): String = entry.stripSuffix(".class").replace('/', '.')

  val jf = new java.util.jar.JarFile(
    jar, true, java.util.zip.ZipFile.OPEN_READ, java.lang.Runtime.Version.parse(release))
  try {
    // entries(), not getEntry: this handle resolves, so getEntry would report every
    // versioned class as having a base copy. module-info is the JDK's own business.
    val classes   = jf.entries().asScala.map(_.getName)
      .filter(n => n.endsWith(".class") && !n.endsWith("module-info.class")).toList
    val versioned = classes.filter(_.startsWith(prefix)).map(_.stripPrefix(prefix)).sorted
    val baseNames = classes.filterNot(_.startsWith("META-INF/versions/")).toSet

    if (versioned.isEmpty)
      sys.error(s"${jar.getName} has no $prefix*.class entries, so JDK $release+ would load the " +
        "base classes from the jar root. Was it packaged before cleanerCompile and ffmCompile ran?")

    val misdispatched = versioned.flatMap { name =>
      val got = Option(jf.getJarEntry(name)).map(_.getRealName)
      if (got.contains(prefix + name)) None
      else Some(s"  $name resolves to ${got.getOrElse("<absent>")}, expected $prefix$name")
    }

    if (misdispatched.nonEmpty)
      sys.error(s"${jar.getName} does not dispatch as a Multi-Release JAR - is `Multi-Release: true` " +
        s"in its manifest?\n" + misdispatched.mkString("\n"))

    // Versioned-only classes (helpers such as ZstdBinding) shadow nothing, so there
    // is no API to compare them against.
    val (overrides, additions) = versioned.partition(baseNames.contains)

    val drift = overrides.flatMap { name =>
      val fqcn = fqcnOf(name)
      val b    = api(baseRelease, fqcn)
      val v    = api(release, fqcn)
      val diff = (b diff v).map("  base only: " + _) ++ (v diff b).map(s"  java$release only: " + _)
      if (diff.isEmpty) None
      else Some(s"$fqcn public API differs between the base and the JDK $release version:\n" +
        diff.mkString("\n"))
    }

    // ... but they must not be public either, or JDK N+ would see a type no other
    // runtime has - an API difference the comparison above cannot catch, since
    // there is no base class to compare with.
    val leaked = additions.map(fqcnOf)
      .filter(fqcn => javapLines(release, fqcn).headOption.exists(_.startsWith("public ")))
      .map(fqcn => s"$fqcn exists only in the JDK $release tree and is public; " +
        "versioned-only classes must be package-private.")

    val problems = drift ++ leaked
    if (problems.nonEmpty) sys.error(s"${jar.getName}:\n" + problems.mkString("\n\n"))

    log.info(s"Multi-Release check: ${jar.getName} - ${overrides.size} class(es) resolve to $prefix on " +
      s"$release and match the base public API" +
      (if (additions.nonEmpty) s", ${additions.size} package-private helper class(es)" else "") + ".")
  } finally jf.close()
}

// Fail the build if the JDK can't load the jar as a module.
def verifyModuleDescriptor(jar: File, log: Logger): Unit = {
  import scala.collection.JavaConverters._
  val refs =
    try java.lang.module.ModuleFinder.of(jar.toPath).findAll().asScala
    catch {
      case e: java.lang.module.FindException =>
        sys.error(s"${jar.getName} is not a valid module: ${Option(e.getCause).getOrElse(e).getMessage}")
    }
  refs.headOption match {
    case Some(ref) =>
      val d = ref.descriptor
      log.info(s"Module check: ${jar.getName} - ${d.toNameAndVersion} exports " +
        d.exports.asScala.map(_.source).toSeq.sorted.mkString(", "))
    case None =>
      sys.error(s"${jar.getName} has no module descriptor")
  }
}
