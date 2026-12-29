package dev.neki

import org.junit.Assert.*
import org.junit.Test

class ParticlePoolTest {
    @Test fun saverCapsOnlyLargeBurstsAndKeepsDisabledParticlesOff() {
        for (count in 0..16) {
            assertEquals(count,burstCount(count,false))
            assertEquals(if (count <= 4) count else 4,burstCount(count,true))
        }
    }

    @Test fun growthPreservesWrappedBirthOrder() {
        var made = 0
        val pool = ParticlePool(64,70) { ++made }
        repeat(64) { pool.acquire(it.toLong()) }
        repeat(7) { pool.acquire(70L) }
        repeat(6) { assertNotNull(pool.acquire(70L)) }
        assertNull(pool.acquire(70L))
        assertEquals((8..64).toList() + (1..7).toList() + (65..70).toList(),(0 until 70).map { pool[it] })
        pool.expire(128L)
        assertEquals(13,pool.count)
        assertEquals(1,pool[0])
    }

    @Test fun repeatedBurstsAllocateOnlyPeakLiveCount() {
        var created = 0
        val pool = ParticlePool(620,800) { ++created }
        repeat(500) { tap ->
            repeat(6) { assertNotNull(pool.acquire(tap*100L)) }
            assertEquals(minOf(42,(tap+1)*6),pool.count)
            assertEquals(pool.count,(0 until pool.count).map { pool[it] }.toSet().size)
        }
        assertEquals(42,created)
        pool.expire(51000L)
        repeat(43) { assertNotNull(pool.acquire(51001L)) }
        assertEquals(43,created)
    }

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

    @Test fun particlesStayInBirthOrderAcrossWrapAndPartialBursts() {
        val pool = ParticlePool(10,5) { LongArray(1) }
        fun tap(now: Long) {
            repeat(2) { pool.acquire(now)?.set(0,now) }
        }
        tap(0)
        tap(3)
        tap(6)
        tap(10)
        assertEquals(listOf(3L,3L,6L,10L,10L), (0 until pool.count).map { pool[it][0] })
        pool.expire(13)
        assertEquals(listOf(6L,10L,10L), (0 until pool.count).map { pool[it][0] })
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
