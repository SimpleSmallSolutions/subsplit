package com.samas.subsplit.core

import java.math.BigInteger
import java.net.InetAddress

/** A set of networks with fast lookup: ranges are merged and sorted, the search is binary. */
class CidrSet(lines: Sequence<String>) {
    private val starts = HashMap<Int, Array<BigInteger>>()
    private val ends = HashMap<Int, Array<BigInteger>>()
    var size = 0
        private set

    init {
        val ranges = hashMapOf<Int, MutableList<Pair<BigInteger, BigInteger>>>(4 to mutableListOf(), 16 to mutableListOf())
        for (raw in lines) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val addr = InetAddress.getByName(line.substringBefore('/'))      // IP literals only, DNS is never queried
            val bytes = addr.address
            val bits = bytes.size * 8
            val prefix = line.substringAfter('/', bits.toString()).toInt()
            val base = BigInteger(1, bytes)
            val hostBits = bits - prefix
            val mask = BigInteger.ONE.shiftLeft(hostBits).subtract(BigInteger.ONE)
            val start = base.andNot(mask)
            ranges.getValue(bytes.size).add(start to start.or(mask))
            size++
        }
        for ((len, lst) in ranges) {
            lst.sortBy { it.first }
            val merged = mutableListOf<Pair<BigInteger, BigInteger>>()
            for ((a, b) in lst) {
                val last = merged.lastOrNull()
                if (last != null && a <= last.second.add(BigInteger.ONE)) merged[merged.size - 1] = last.first to maxOf(last.second, b)
                else merged += a to b
            }
            starts[len] = merged.map { it.first }.toTypedArray()
            ends[len] = merged.map { it.second }.toTypedArray()
        }
    }

    operator fun contains(ip: String): Boolean {
        val bytes = try { InetAddress.getByName(ip).address } catch (e: Exception) { return false }
        val v = BigInteger(1, bytes)
        val s = starts[bytes.size] ?: return false
        var lo = 0
        var hi = s.size - 1
        var idx = -1
        while (lo <= hi) {                                   // the last start <= v
            val mid = (lo + hi) ushr 1
            if (s[mid] <= v) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        return idx >= 0 && v <= ends.getValue(bytes.size)[idx]
    }
}
