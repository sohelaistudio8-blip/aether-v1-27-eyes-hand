package com.yasin.assistant.util

/**
 * 1.20.6: one stop switch for every running phone task (the "eyes", typing, scrolling,
 * YouTube steps, phone_task, playbooks). Stop sets the flag; every loop and every step checks
 * it before it acts. A stopped run never starts again by itself: a new [begin] is needed,
 * which only a new user request does.
 */
object RunControl {
    @Volatile
    private var stopped = false
    @Volatile
    private var generation = 0L
    @Volatile
    private var stopAt = 0L

    /** Start a new run: clears the stop flag. Returns the run generation. */
    fun begin(): Long {
        generation++
        stopped = false
        return generation
    }

    /** Stop now. Every pending step must abort. */
    fun stop() {
        stopped = true
        stopAt = System.currentTimeMillis()
    }

    fun isStopped(): Boolean = stopped

    /** True when a stop was requested for this run generation (blocks auto restart). */
    fun isStopped(gen: Long): Boolean = stopped && gen == generation

    fun stopTime(): Long = stopAt

    /** Canonical reply when a task aborts because of Stop. */
    const val STOPPED_LINE = "Stopped by Yasin. Nothing else was done."

    fun stoppedResult(): String = STOPPED_LINE
}
