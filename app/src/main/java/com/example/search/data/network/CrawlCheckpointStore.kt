package com.example.search.data.network

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CrawlCheckpoint(
    val seedUrl: String,
    val visitedUrls: List<String>,
    val pendingQueue: List<Pair<String, Int>>,
    val simHashes: List<Long>,
    val savedAtMs: Long = System.currentTimeMillis()
)

/**
 * Persists and restores crawler frontier state as JSON so large or infinite crawls
 * can be paused, interrupted, or resumed cleanly across app restarts.
 */
object CrawlCheckpointStore {

    private const val CHECKPOINT_FILE = "crawl_checkpoint.json"

    fun encode(checkpoint: CrawlCheckpoint): String {
        val obj = JSONObject()
        obj.put("seedUrl", checkpoint.seedUrl)
        obj.put("savedAtMs", checkpoint.savedAtMs)
        obj.put("visited", JSONArray(checkpoint.visitedUrls.take(500)))
        val queueArr = JSONArray()
        for ((url, depth) in checkpoint.pendingQueue.take(500)) {
            queueArr.put(JSONObject().put("u", url).put("d", depth))
        }
        obj.put("queue", queueArr)
        val hashArr = JSONArray()
        for (h in checkpoint.simHashes.take(500)) {
            hashArr.put(h)
        }
        obj.put("hashes", hashArr)
        return obj.toString()
    }

    fun decode(raw: String): CrawlCheckpoint? {
        return runCatching {
            val obj = JSONObject(raw)
            val seed = obj.optString("seedUrl").trim()
            if (seed.isBlank()) return null

            val visitedArr = obj.optJSONArray("visited") ?: JSONArray()
            val visited = ArrayList<String>(visitedArr.length())
            for (i in 0 until visitedArr.length()) {
                val u = visitedArr.optString(i)
                if (u.isNotBlank()) visited.add(u)
            }

            val queueArr = obj.optJSONArray("queue") ?: JSONArray()
            val queue = ArrayList<Pair<String, Int>>(queueArr.length())
            for (i in 0 until queueArr.length()) {
                val item = queueArr.optJSONObject(i) ?: continue
                val u = item.optString("u")
                val d = item.optInt("d", 0)
                if (u.isNotBlank()) queue.add(u to d)
            }

            val hashArr = obj.optJSONArray("hashes") ?: JSONArray()
            val hashes = ArrayList<Long>(hashArr.length())
            for (i in 0 until hashArr.length()) {
                hashes.add(hashArr.optLong(i))
            }

            CrawlCheckpoint(
                seedUrl = seed,
                visitedUrls = visited,
                pendingQueue = queue,
                simHashes = hashes,
                savedAtMs = obj.optLong("savedAtMs", System.currentTimeMillis())
            )
        }.getOrNull()
    }

    fun save(filesDir: File, checkpoint: CrawlCheckpoint) {
        runCatching {
            val file = File(filesDir, CHECKPOINT_FILE)
            file.writeText(encode(checkpoint), Charsets.UTF_8)
        }
    }

    fun load(filesDir: File): CrawlCheckpoint? {
        val file = File(filesDir, CHECKPOINT_FILE)
        if (!file.exists()) return null
        return runCatching { decode(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun clear(filesDir: File) {
        runCatching {
            val file = File(filesDir, CHECKPOINT_FILE)
            if (file.exists()) file.delete()
        }
    }
}
