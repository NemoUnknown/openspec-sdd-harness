package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.NextWorkflowOutcome
import dev.sdd.harness.core.id.GateId
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals

class NextCommandOutcomeTest {
    @Test
    fun `blocked next renders missing gates and returns domain failure`() {
        val out = ByteArrayOutputStream()

        val exit = renderNextOutcome(
            NextWorkflowOutcome.Blocked(linkedSetOf(GateId("project-context-valid"))),
            PrintStream(out),
        )

        assertEquals(1, exit)
        assertEquals("Workflow feature: blocked (project-context-valid)\n", out.toString())
    }

    @Test
    fun `unavailable next renders stable reason and returns domain failure`() {
        val out = ByteArrayOutputStream()

        val exit = renderNextOutcome(NextWorkflowOutcome.NoActionAvailable, PrintStream(out))

        assertEquals(1, exit)
        assertEquals("Workflow feature: no action available\n", out.toString())
    }
}
