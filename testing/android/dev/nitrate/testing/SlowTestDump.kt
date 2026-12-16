package dev.nitrate.testing

import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A test still running after [after] ms prints where every thread is, then again every [every]
 * ms until it ends, so a test that's slow only on CI says what it waits for (the output lands in
 * the test results Build keeps). Costs nothing for tests that finish in time.
 */
class SlowTestDump(private val after: Long = 60_000, private val every: Long = 30_000) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val started = System.currentTimeMillis()
            val timer = java.util.Timer("slow-test-dump", true)
            timer.scheduleAtFixedRate(object : java.util.TimerTask() {
                override fun run() {
                    val seconds = (System.currentTimeMillis() - started) / 1000
                    // English on purpose: a test log only developers read.
                    val out = StringBuilder("== ${description.methodName} still running after $seconds s; threads:\n")
                    Thread.getAllStackTraces().forEach { (thread, stack) ->
                        if (stack.isEmpty()) return@forEach
                        out.append("-- ${thread.name} (${thread.state})\n")
                        stack.take(40).forEach { out.append("    at $it\n") }
                    }
                    println(out)
                }
            }, after, every)
            try {
                base.evaluate()
            } finally {
                timer.cancel()
            }
        }
    }
}
