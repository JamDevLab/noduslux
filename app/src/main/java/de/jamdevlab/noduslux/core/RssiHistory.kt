package de.jamdevlab.noduslux.core

class RssiSample(val time: Long, val rssi: Int)

/**
 * Bounded RSSI history per address: samples older than [windowMs] are dropped, each device keeps at most
 * [maxPerDevice] samples, and at most [maxDevices] devices are kept (the one updated longest ago goes first).
 */
class RssiHistory(private val windowMs: Long = 180_000, private val maxPerDevice: Int = 240, private val maxDevices: Int = 100) {
    // Access order: a device that gets a new sample moves to the end, so the first key is the stalest.
    private val data = LinkedHashMap<String, ArrayDeque<RssiSample>>()

    fun add(address: String, time: Long, rssi: Int) {
        val q = data.remove(address) ?: ArrayDeque()
        data[address] = q
        q.addLast(RssiSample(time, rssi))
        while (q.size > maxPerDevice || q.first().time < time - windowMs) q.removeFirst()
        while (data.size > maxDevices) data.remove(data.keys.first())
    }

    fun samples(address: String): List<RssiSample> = data[address]?.toList().orEmpty()

    fun clear() = data.clear()
}

/** Numbers behind the signal chart of one device. */
object RssiChart {
    /** Trailing moving average over [window] samples; same length as the input. */
    fun smooth(values: List<Int>, window: Int = 5): List<Double> =
        values.indices.map { i -> values.subList(maxOf(0, i - window + 1), i + 1).average() }

    /** Warmer (1), colder (-1) or the same (0): the last [span] samples against the [span] before. Needs 2 * span samples. */
    fun trend(values: List<Int>, span: Int = 4, threshold: Int = 3): Int {
        if (values.size < 2 * span) return 0
        val now = values.takeLast(span).average()
        val before = values.subList(values.size - 2 * span, values.size - span).average()
        return Ble.trend(before.toInt(), now.toInt(), threshold)
    }
}
