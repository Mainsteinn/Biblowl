package dev.mainstein.biblowl

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Runs [BookFuzzer] under Jazzer for -PfuzzSeconds seconds; skipped in normal test runs. */
class JazzerFuzzTest {
    @Test fun fuzzBooks() {
        val seconds = System.getProperty("fuzz.seconds")?.toIntOrNull() ?: 0
        assumeTrue("Pass -PfuzzSeconds to run Jazzer", seconds > 0)
        val out = File(System.getProperty("fuzz.dir") ?: "build/fuzz").apply { mkdirs() }
        val corpus = File(out, "corpus").apply { mkdirs() }
        for (t in BookFuzzer.Target.entries) File(corpus, "seed-${t.name.lowercase()}").writeBytes(BookFuzzer.input(t, t.seed()))
        val log = File(out, "jazzer.log")
        val java = File(System.getProperty("java.home"), "bin/java").path
        val code = ProcessBuilder(
            java, "-Xss4m", "-cp", System.getProperty("java.class.path"),
            "com.code_intelligence.jazzer.Jazzer",
            "--target_class=dev.mainstein.biblowl.BookFuzzer",
            "--instrumentation_includes=dev.mainstein.biblowl.**:org.jsoup.**",
            "--reproducer_path=${out.path}",
            "-artifact_prefix=${out.path}/",
            "-max_total_time=$seconds",
            "-rss_limit_mb=4096",
            "-timeout=20",
            corpus.path,
        ).redirectErrorStream(true).redirectOutput(log).start().waitFor()
        assertEquals("Jazzer found a problem, see $log", 0, code)
    }
}
