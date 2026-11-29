plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.test.retry) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
}

// No test task runs for ever: a hang fails the task after 30 minutes (the whole suite takes about
// 12 on GitHub), and any single test still running after 3 minutes is named in the log every minute,
// so a hang says where it is instead of holding CI until GitHub's own limit.
subprojects {
    tasks.withType<Test>().configureEach {
        timeout.set(java.time.Duration.ofMinutes(30))
        addTestListener(SlowTestWatch())
    }
}

/** Names tests still running after [after], once a minute, until they finish. */
class SlowTestWatch(private val after: java.time.Duration = java.time.Duration.ofMinutes(3)) : TestListener {
    private val running = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Transient private var timer: java.util.Timer? = null

    override fun beforeSuite(suite: TestDescriptor) {
        if (suite.parent != null || timer != null) return
        timer = java.util.Timer("slow-test-watch", true).apply {
            scheduleAtFixedRate(object : java.util.TimerTask() {
                override fun run() {
                    val now = System.currentTimeMillis()
                    running.forEach { (name, start) ->
                        val minutes = (now - start) / 60_000
                        if (now - start >= after.toMillis()) println("Still running after $minutes min: $name")
                    }
                }
            }, 60_000L, 60_000L)
        }
    }

    override fun afterSuite(suite: TestDescriptor, result: TestResult) {
        if (suite.parent == null) { timer?.cancel(); timer = null; running.clear() }
    }

    override fun beforeTest(test: TestDescriptor) { running["${test.className}.${test.name}"] = System.currentTimeMillis() }
    override fun afterTest(test: TestDescriptor, result: TestResult) { running.remove("${test.className}.${test.name}") }
}

// On GitHub (CI set), a failed test runs once more: a timing flake passes the second time, a real
// failure fails twice. Both show in the report, so flaky tests can still be found and fixed.
// Locally a failure stays a failure.
if (System.getenv("CI") != null) {
    subprojects {
        apply(plugin = "org.gradle.test-retry")
        tasks.withType<Test>().configureEach {
            extensions.configure<org.gradle.testretry.TestRetryTaskExtension> {
                maxRetries.set(1)
                maxFailures.set(5)
                failOnPassedAfterRetry.set(false)
            }
        }
    }
}
