package dev.sdd.harness.agent.local

object ProbeFixtureMain {
    @JvmStatic
    fun main(args: Array<String>) {
        when (args.last()) {
            "success" -> println("fixture 1.2.3")
            "failure" -> kotlin.system.exitProcess(7)
            "oversized" -> print("x".repeat(70_000))
            "slow" -> Thread.sleep(10_000)
        }
    }
}
