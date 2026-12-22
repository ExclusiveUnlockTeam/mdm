package com.mdm.agent.vpn

import java.io.File
import java.util.Arrays

/**
 * Stores downloaded DNS blocklist files as sorted, deduplicated 64-bit FNV-1a
 * domain hashes for low memory footprint (~8 bytes per domain) and fast binary search.
 */
class BlocklistStore {
    private val lists = LinkedHashMap<String, LongArray>()
    private val counts = LinkedHashMap<String, Int>()

    @Synchronized
    fun loadFile(listName: String, file: File): Int {
        if (!file.isFile) return 0
        val temp = ArrayList<Long>()
        runCatching {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    parseDomainFromLine(raw)?.let { domain ->
                        temp.add(DnsCore.hashDomain(domain))
                    }
                }
            }
        }
        val arr = compactSortedHashes(temp)
        lists[listName] = arr
        counts[listName] = arr.size
        return arr.size
    }

    @Synchronized
    fun loadDomains(listName: String, domains: Collection<String>): Int {
        val temp = ArrayList<Long>(domains.size)
        domains.forEach { raw ->
            parseDomainFromLine(raw)?.let { domain ->
                temp.add(DnsCore.hashDomain(domain))
            }
        }
        val arr = compactSortedHashes(temp)
        lists[listName] = arr
        counts[listName] = arr.size
        return arr.size
    }

    @Synchronized
    fun removeList(listName: String) {
        lists.remove(listName)
        counts.remove(listName)
    }

    @Synchronized
    fun copySnapshot(): BlocklistStore {
        val copy = BlocklistStore()
        copy.lists.putAll(lists)
        copy.counts.putAll(counts)
        return copy
    }

    /** Returns the name of the list blocking this domain (or parent domain), or null. */
    @Synchronized
    fun blockingList(domain: String): String? {
        if (lists.isEmpty()) return null
        var n = domain.trim().lowercase().trimEnd('.')
        if (n.isEmpty()) return null
        while (true) {
            val h = DnsCore.hashDomain(n)
            for ((name, hashes) in lists) {
                if (Arrays.binarySearch(hashes, h) >= 0) return name
            }
            val dot = n.indexOf('.')
            if (dot < 0) return null
            n = n.substring(dot + 1)
            if (n.isEmpty() || n.indexOf('.') < 0) return null
        }
    }

    @Synchronized
    fun totalDomains(): Int = counts.values.sum()

    @Synchronized
    fun listCounts(): Map<String, Int> = counts.toMap()

    companion object {
        internal fun parseDomainFromLine(raw: String): String? {
            var line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) return null
            if (line.startsWith("0.0.0.0 ")) line = line.substring(8).trim()
            else if (line.startsWith("127.0.0.1 ")) line = line.substring(10).trim()
            if (line.startsWith("||") && line.endsWith("^")) {
                line = line.substring(2, line.length - 1)
            }
            val clean = line.lowercase().trimEnd('.')
            return if (clean.indexOf('.') > 0 && clean.none { it.isWhitespace() }) clean else null
        }

        private fun compactSortedHashes(values: List<Long>): LongArray {
            if (values.isEmpty()) return LongArray(0)
            val arr = LongArray(values.size) { values[it] }
            Arrays.sort(arr)
            var write = 0
            for (i in arr.indices) {
                if (i == 0 || arr[i] != arr[i - 1]) {
                    arr[write++] = arr[i]
                }
            }
            return if (write == arr.size) arr else arr.copyOf(write)
        }
    }
}
