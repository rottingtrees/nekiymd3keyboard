package dev.neki

import org.junit.Assert.*
import org.junit.Test

class ParticlePoolTest {
    @Test fun slowDenseBurstsKeepTheirFullLifetime() {
        var allocations = 0
        val pool = ParticlePool(2480,800) { ++allocations }
        repeat(50) { tap ->
            repeat(16) { assertNotNull(pool.acquire(50L*tap)) }
        }
        assertNull(pool.acquire(2479))
        assertEquals(1,pool[0])
        pool.expire(2480)
        assertEquals(784,pool.count)
        assertEquals(17,pool[0])
        repeat(16) { assertEquals(it+1,pool.acquire(2500)) }
        assertEquals(800,allocations)
        pool.expire(4979)
        assertEquals(16,pool.count)
        pool.expire(4980)
        assertEquals(0,pool.count)
    }

    @Test fun trajectoriesStayVisibleWithoutChangingShortFlights() {
        assertEquals(60f,particleAxis(50f,10f,100f,4f),0f)
        for (extent in listOf(1f,48f,320f)) {
            val inset = minOf(extent/2,18f)
            for (start in listOf(0f,extent/2,extent)) {
                for (delta in -2000..2000 step 10) {
                    assertTrue(particleAxis(start,delta.toFloat(),extent,18f) in inset..(extent-inset))
                }
            }
        }
    }
}
