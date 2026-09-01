package dev.sdd.harness.agent.local

import java.nio.file.Files
import java.nio.file.Path

object ProbeFixtureMain {
    @JvmStatic
    fun main(args: Array<String>) {
        when (args.first()) {
            "success" -> println("fixture 1.2.3")
            "failure" -> kotlin.system.exitProcess(7)
            "oversized" -> print("x".repeat(70_000))
            "slow" -> {
                Files.writeString(Path.of(args[1]), ProcessHandle.current().pid().toString())
                ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-cp",
                    System.getProperty("java.class.path"),
                    ProbeFixtureMain::class.qualifiedName!!,
                    "descendant",
                    args[2],
                ).inheritIO().start()
                Thread.sleep(30_000)
            }
            "descendant" -> {
                Files.writeString(Path.of(args[1]), ProcessHandle.current().pid().toString())
                Thread.sleep(30_000)
            }
        }
    }
}
