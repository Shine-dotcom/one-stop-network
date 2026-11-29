package com.example.one_stop_network.evaluation.calculation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class CalculationRedis {
    private static final DefaultRedisScript<Long> RENEW = new DefaultRedisScript<>("if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('pexpire',KEYS[1],ARGV[2]) else return 0 end", Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end", Long.class);
    private final StringRedisTemplate redis;
    private final Duration ttl, archive;
    public CalculationRedis(StringRedisTemplate redis, @Value("${evaluation.calculation.lock-seconds:60}") long seconds,
                            @Value("${evaluation.calculation.archive-days:30}") long days) {
        this.redis=redis; ttl=Duration.ofSeconds(Math.max(3,seconds)); archive=Duration.ofDays(Math.max(1,days));
    }
    public static String scopeKey(CalculationSource.Scope scope) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString((scope.academicYear()+"\n"+scope.classCode()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    /** 班级锁被其他任务占用：队列应重新排队而不是计入失败次数。 */
    public static class LockBusyException extends IllegalStateException {
        public LockBusyException(String message) { super(message); }
    }
    public Lease acquire(CalculationSource.Scope scope) {
        String key="evaluation:lock:"+scopeKey(scope), token=UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, ttl))) throw new LockBusyException("Calculation is already running");
        return new Lease(key,token);
    }
    public final class Lease implements AutoCloseable {
        private final String key,token;
        private final AtomicBoolean lost=new AtomicBoolean();
        private final ScheduledExecutorService heartbeat=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"evaluation-lock-renew");t.setDaemon(true);return t;});
        Lease(String key,String token) {
            this.key=key;this.token=token;
            heartbeat.scheduleAtFixedRate(()->{try { check(); } catch(RuntimeException ex) { lost.set(true); }},ttl.toMillis()/3,ttl.toMillis()/3,TimeUnit.MILLISECONDS);
        }
        public void check() {
            if(lost.get()) throw new IllegalStateException("Calculation lock lost");
            try {
                Long result=redis.execute(RENEW,List.of(key),token,Long.toString(ttl.toMillis()));
                if(!Long.valueOf(1).equals(result)) {lost.set(true);throw new IllegalStateException("Calculation lock lost");}
            } catch(RuntimeException ex) {lost.set(true);throw ex;}
        }
        @Override public void close() {
            heartbeat.shutdownNow();
            try { redis.execute(RELEASE,List.of(key),token); } catch(RuntimeException ignored) { /* token expires */ }
        }
    }
    /** Per-generation diagnostic/idempotency set: never used as a delta accumulator. */
    public void records(String generation,Long studentId,Set<Long> ids) {
        try {
            String key="evaluation:records:"+generation+":"+studentId;
            if(!ids.isEmpty()) redis.opsForSet().add(key,ids.stream().map(String::valueOf).toArray(String[]::new));
            redis.expire(key,archive);
        } catch(RuntimeException ignored) { /* SQL calculation does not depend on cache */ }
    }
    public Optional<String> state(String generation) {
        try {return Optional.ofNullable(redis.opsForValue().get("evaluation:state:"+generation));}catch(RuntimeException ex){return Optional.empty();}
    }
    public void state(String generation,String state,int completed,int total) {
        try {redis.opsForValue().set("evaluation:state:"+generation,state+":"+completed+":"+total,archive);}catch(RuntimeException ignored) { }
    }
    public void cache(String generation,List<ScoreSnapshot> scores) {
        String hash="evaluation:scores:"+generation, ranks="evaluation:ranks:"+generation;
        try {
            Map<String,String> values=new HashMap<>();
            for(ScoreSnapshot s:scores) {
                String p=s.studentId+":";
                values.put(p+"year",s.academicYear);values.put(p+"class",s.classCode);values.put(p+"number",s.studentNumber);
                values.put(p+"MORAL",s.moral.toPlainString());values.put(p+"ACADEMIC",s.academic.toPlainString());values.put(p+"PHYSICAL",s.physical.toPlainString());
                values.put(p+"AESTHETIC",s.aesthetic.toPlainString());values.put(p+"LABOR",s.labor.toPlainString());values.put(p+"total",s.total.toPlainString());
                values.put(p+"rank",Integer.toString(s.classRank));values.put(p+"time",s.calculatedAt.toString());
                values.put(p+"participating",Boolean.toString(s.isParticipating()));
                // 冻结/不参评学生不进排名 ZSet，但名单条目保留。
                if(s.isParticipating()) redis.opsForZSet().add(ranks,s.studentNumber,s.total.doubleValue());
            }
            values.put("_students",scores.stream().map(s->s.studentId.toString()).collect(java.util.stream.Collectors.joining(",")));
            // A single HSET installs all five components and metadata atomically.
            redis.opsForHash().putAll(hash,values);redis.expire(hash,archive);redis.expire(ranks,archive);
            redis.opsForValue().set("evaluation:complete:"+generation,Integer.toString(scores.size()),archive);
            state(generation,"COMPLETED",scores.size(),scores.size());
        } catch(RuntimeException ignored) { /* no complete marker means readers fall back to SQL */ }
    }
    public Optional<List<ScoreSnapshot>> cached(String generation) {
        try {
            String complete=redis.opsForValue().get("evaluation:complete:"+generation);
            if(complete==null) return Optional.empty();
            Map<Object,Object> values=redis.opsForHash().entries("evaluation:scores:"+generation);
            Object roster=values.get("_students");if(roster==null) return Optional.empty();
            List<ScoreSnapshot> result=new ArrayList<>();
            if(!roster.toString().isEmpty()) for(String id:roster.toString().split(",")) {
                String p=id+":";ScoreSnapshot s=new ScoreSnapshot();s.studentId=Long.valueOf(id);s.generation=generation;
                s.academicYear=values.get(p+"year").toString();s.classCode=values.get(p+"class").toString();s.studentNumber=values.get(p+"number").toString();
                s.moral=new java.math.BigDecimal(values.get(p+"MORAL").toString());s.academic=new java.math.BigDecimal(values.get(p+"ACADEMIC").toString());s.physical=new java.math.BigDecimal(values.get(p+"PHYSICAL").toString());
                s.aesthetic=new java.math.BigDecimal(values.get(p+"AESTHETIC").toString());s.labor=new java.math.BigDecimal(values.get(p+"LABOR").toString());s.total=new java.math.BigDecimal(values.get(p+"total").toString());
                Object frozenFlag=values.get(p+"participating");
                s.participating=frozenFlag==null || Boolean.parseBoolean(frozenFlag.toString());
                if(s.participating) {
                    Double rankedScore=redis.opsForZSet().score("evaluation:ranks:"+generation,s.studentNumber);
                    if(rankedScore==null || Double.compare(rankedScore,s.total.doubleValue())!=0) return Optional.empty();
                    Long higher=redis.opsForZSet().count("evaluation:ranks:"+generation,Math.nextUp(rankedScore),Double.POSITIVE_INFINITY);
                    if(higher==null) return Optional.empty();
                    s.classRank=Math.toIntExact(higher+1);
                    // Extremely large decimal scores may collapse to the same Redis double; SQL resolves those ranks.
                    if(s.classRank!=Integer.parseInt(values.get(p+"rank").toString())) return Optional.empty();
                } else s.classRank=0;
                s.calculatedAt=java.time.Instant.parse(values.get(p+"time").toString());result.add(s);
            }
            if(result.size()!=Integer.parseInt(complete)) return Optional.empty();
            result.sort(Comparator.comparingInt((ScoreSnapshot s)->s.classRank).thenComparing(s->s.studentId));return Optional.of(result);
        } catch(RuntimeException ex) {return Optional.empty();}
    }
}
