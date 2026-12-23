/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jdbi.v3.benchmark;

import java.util.concurrent.TimeUnit;

import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.config.internal.ConfigCache;
import org.jdbi.v3.core.config.internal.ConfigCaches;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures concurrent cache hits on two keys that share a ConcurrentHashMap bin. "Aa" and "BB"
 * have the same String hash code: "Aa" is cached first and heads the bin, "BB" sits behind it.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Measurement(time = 5)
@Warmup(time = 2)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Threads(Threads.MAX)
@Fork(1)
public class ConfigCachesBenchmark {

    private static final ConfigCache<String, String> CACHE = ConfigCaches.declare(key -> key);

    private ConfigRegistry config;

    @Setup
    public void setup() {
        config = new ConfigRegistry();
        CACHE.get("Aa", config);
        CACHE.get("BB", config);
    }

    @Benchmark
    public String hitFirstInBin() {
        return CACHE.get("Aa", config);
    }

    @Benchmark
    public String hitBehindFirstInBin() {
        return CACHE.get("BB", config);
    }
}
