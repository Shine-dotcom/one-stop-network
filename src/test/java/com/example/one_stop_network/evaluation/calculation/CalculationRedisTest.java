package com.example.one_stop_network.evaluation.calculation;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.RedisScript;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class CalculationRedisTest {
    @Test void unavailableLockFailsClosedButCacheFailuresAreOptional() {
        StringRedisTemplate template=mock(StringRedisTemplate.class);
        when(template.opsForValue()).thenThrow(new IllegalStateException("redis down"));
        CalculationRedis redis=new CalculationRedis(template,60,30);
        assertThrows(IllegalStateException.class,()->redis.acquire(new CalculationSource.Scope("2026","A")));
        assertDoesNotThrow(()->redis.cache("g",List.of()));
        assertDoesNotThrow(()->redis.records("g",1L,Set.of(2L)));
    }
    @Test void absentCompleteMarkerAndPartialHashAreCacheMisses() {
        StringRedisTemplate template=mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked") ValueOperations<String,String> values=mock(ValueOperations.class);
        @SuppressWarnings("unchecked") HashOperations<String,Object,Object> hashes=mock(HashOperations.class);
        when(template.opsForValue()).thenReturn(values);when(template.opsForHash()).thenReturn(hashes);
        CalculationRedis redis=new CalculationRedis(template,60,30);
        assertTrue(redis.cached("g").isEmpty());
        when(values.get("evaluation:complete:g")).thenReturn("1");
        when(hashes.entries("evaluation:scores:g")).thenReturn(Map.of("_students","1","1:year","2026"));
        assertTrue(redis.cached("g").isEmpty());
    }
    @Test void leaseUsesOwnedScriptsAndStopsAfterOwnershipLost() {
        StringRedisTemplate template=mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked") ValueOperations<String,String> values=mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        CalculationRedis redis=new CalculationRedis(template,60,30);
        try(CalculationRedis.Lease lease=redis.acquire(new CalculationSource.Scope("2026","A"))) {
            // Default null script result means no ownership; a lost lease cannot be revived.
            assertThrows(IllegalStateException.class,lease::check);
            assertThrows(IllegalStateException.class,lease::check);
        }
        verify(template,never()).delete(anyString());
        verify(template,times(1)).execute(any(RedisScript.class),anyList(),anyString(),anyString());
        verify(template,times(1)).execute(any(RedisScript.class),anyList(),anyString());
    }
    @Test void lockHeldByAnotherTaskIsSignalledAsLockBusy() {
        StringRedisTemplate template=mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked") ValueOperations<String,String> values=mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(false);
        CalculationRedis redis=new CalculationRedis(template,60,30);
        assertThrows(CalculationRedis.LockBusyException.class,()->redis.acquire(new CalculationSource.Scope("2026","A")));
    }
    @Test void frozenSnapshotsStayCachedWithoutRankingLookup() {
        StringRedisTemplate template=mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked") ValueOperations<String,String> values=mock(ValueOperations.class);
        @SuppressWarnings("unchecked") HashOperations<String,Object,Object> hashes=mock(HashOperations.class);
        @SuppressWarnings("unchecked") ZSetOperations<String,String> zset=mock(ZSetOperations.class);
        when(template.opsForValue()).thenReturn(values);when(template.opsForHash()).thenReturn(hashes);when(template.opsForZSet()).thenReturn(zset);
        CalculationRedis redis=new CalculationRedis(template,60,30);
        ScoreSnapshot frozen=new ScoreSnapshot();
        frozen.generation="g";frozen.academicYear="2026";frozen.classCode="A";frozen.studentId=2L;frozen.studentNumber="S2";
        frozen.moral=java.math.BigDecimal.ZERO;frozen.academic=java.math.BigDecimal.ZERO;frozen.physical=java.math.BigDecimal.ZERO;
        frozen.aesthetic=java.math.BigDecimal.ZERO;frozen.labor=java.math.BigDecimal.ZERO;frozen.total=java.math.BigDecimal.ZERO;
        frozen.participating=false;frozen.classRank=0;frozen.calculatedAt=java.time.Instant.now();
        redis.cache("g",List.of(frozen));
        // 冻结学生名单保留但不进排名 ZSet。
        verify(zset,never()).add(anyString(),anyString(),anyDouble());
        when(values.get("evaluation:complete:g")).thenReturn("1");
        Map<Object,Object> entries=new java.util.HashMap<>();
        entries.put("_students","2");entries.put("2:year","2026");entries.put("2:class","A");entries.put("2:number","S2");
        entries.put("2:MORAL","0");entries.put("2:ACADEMIC","0");entries.put("2:PHYSICAL","0");entries.put("2:AESTHETIC","0");entries.put("2:LABOR","0");
        entries.put("2:total","0");entries.put("2:rank","0");entries.put("2:time",frozen.calculatedAt.toString());entries.put("2:participating","false");
        when(hashes.entries("evaluation:scores:g")).thenReturn(entries);
        java.util.Optional<List<ScoreSnapshot>> cached=redis.cached("g");
        assertTrue(cached.isPresent());
        assertEquals(0,cached.get().get(0).classRank);
        assertFalse(cached.get().get(0).isParticipating());
        verify(zset,never()).score(anyString(),anyString());
    }
}
