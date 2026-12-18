package com.mohamedramadan.masareefi

import com.mohamedramadan.masareefi.data.rebindLatest
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class RebindLatestTest {

    @Test
    fun `rebinds to the new instance and emits nothing while null`() = runBlocking {
        val instance = MutableStateFlow<String?>("old")
        val seen = mutableListOf<String>()
        val job = async {
            instance.rebindLatest { flowOf(it) }.collect { seen.add(it) }
        }
        awaitSeen(seen, listOf("old"))

        // Restore swap in progress: no emission, collectors keep "old".
        instance.value = null
        delay(100)
        assertEquals(listOf("old"), seen)

        // Restored database published: data rebinds in place.
        instance.value = "restored"
        awaitSeen(seen, listOf("old", "restored"))
        job.cancel()
    }

    private suspend fun awaitSeen(seen: List<String>, expected: List<String>) {
        withTimeout(5_000) {
            while (seen != expected) delay(10)
        }
    }
}
