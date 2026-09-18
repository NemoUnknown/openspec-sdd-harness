package dev.sdd.harness.openspec

import java.nio.file.Files
import java.nio.file.Path

/** Real processes exercise pipe ownership, byte limits and process-tree cleanup. */
object OpenSpecFixtureMain {
    @JvmStatic
    fun main(args: Array<String>) {
        when (args[0]) {
            "json" -> print(args[1])
            "invalid-utf8" -> System.out.write(byteArrayOf(0xc3.toByte(), 0x28))
            "invalid-stderr" -> { print(args[1]); System.err.write(byteArrayOf(0xc3.toByte(), 0x28)) }
            "nonzero" -> { System.err.print("SECRET /private/project /private/executable TOKEN=value"); kotlin.system.exitProcess(7) }
            "stdout-limit", "stderr-limit", "both-limit" -> {
                val size = args[1].toInt()
                if (args[0] != "stderr-limit") System.out.write(ByteArray(size) { 32 })
                if (args[0] != "stdout-limit") System.err.write(ByteArray(size) { 32 })
            }
            "sleep", "held-output" -> {
                Files.writeString(Path.of(args[1]), ProcessHandle.current().pid().toString())
                ProcessBuilder(javaCommand() + listOf("child", args[2])).inheritIO().start()
                while (!Files.exists(Path.of(args[2]))) Thread.sleep(5)
                Thread.sleep(250)
                if (args[0] == "sleep") Thread.sleep(30_000)
            }
            "child" -> {
                Files.writeString(Path.of(args[1]), ProcessHandle.current().pid().toString())
                repeat(3_000) { System.out.print(" "); System.out.flush(); Thread.sleep(10) }
            }
        }
    }

    fun javaCommand(): List<String> = listOf(
        Path.of(System.getProperty("java.home"), "bin/java").toString(), "-cp",
        listOf(OpenSpecFixtureMain::class.java.protectionDomain.codeSource.location.toURI(),
            kotlin.Unit::class.java.protectionDomain.codeSource.location.toURI())
            .joinToString(java.io.File.pathSeparator) { Path.of(it).toString() },
        OpenSpecFixtureMain::class.java.name,
    )
}
