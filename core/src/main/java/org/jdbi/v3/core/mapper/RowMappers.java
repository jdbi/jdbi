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
package org.jdbi.v3.core.mapper;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.config.JdbiConfig;
import org.jdbi.v3.core.generic.GenericType;
import org.jdbi.v3.core.interceptor.JdbiInterceptionChainHolder;
import org.jdbi.v3.core.internal.CompositeRowMapper;
import org.jdbi.v3.core.internal.CopyOnWriteHashMap;
import org.jdbi.v3.core.internal.PrefixedMapperKey;
import org.jdbi.v3.core.mapper.reflect.internal.PojoMapperFactory;
import org.jdbi.v3.core.statement.Query;
import org.jdbi.v3.meta.Alpha;

/**
 * Configuration registry for {@link RowMapperFactory} instances.
 */
public class RowMappers implements JdbiConfig<RowMappers> {

    private final JdbiInterceptionChainHolder<RowMapper<?>, RowMapperFactory> inferenceInterceptors;

    private final List<RowMapperFactory> factories;
    private final Map<Type, Optional<RowMapper<?>>> cache;
    private final Map<PrefixedMapperKey, Optional<RowMapper<?>>> prefixedCache;

    private ConfigRegistry registry;

    public RowMappers() {
        inferenceInterceptors = new JdbiInterceptionChainHolder<>(InferredRowMapperFactory::new);
        factories = new CopyOnWriteArrayList<>();
        cache = new CopyOnWriteHashMap<>();
        prefixedCache = new CopyOnWriteHashMap<>();
        register(MapEntryMapper.factory());
        register(new PojoMapperFactory());
        register(new OptionalRowMapperFactory());
    }

    private RowMappers(RowMappers that) {
        factories = new CopyOnWriteArrayList<>(that.factories);
        cache = new CopyOnWriteHashMap<>(that.cache);
        prefixedCache = new CopyOnWriteHashMap<>(that.prefixedCache);
        inferenceInterceptors = new JdbiInterceptionChainHolder<>(that.inferenceInterceptors);
    }

    @Override
    public void setRegistry(ConfigRegistry registry) {
        this.registry = registry;
    }

    /**
     * Returns the {@link JdbiInterceptionChainHolder} for the RowMapper inference. This chain allows registration of custom interceptors to change the standard type
     * inference for the {@link RowMappers#register(RowMapper)} method.
     */
    @Alpha
    public JdbiInterceptionChainHolder<RowMapper<?>, RowMapperFactory> getInferenceInterceptors() {
        return inferenceInterceptors;
    }

    /**
     * Register a row mapper which will have its parameterized type inspected to determine what it maps to.
     * Will be used with {@link Query#mapTo(Class)} for registered mappings.
     * <p>
     * The parameter must be concretely parameterized, we use the type argument T to
     * determine if it applies to a given type.
     * <p>
     * {@link java.lang.Object} is not supported as a concrete parameter type.
     *
     * @param mapper the row mapper
     * @return this
     * @throws UnsupportedOperationException if the RowMapper is not a concretely parameterized type
     */
    public RowMappers register(RowMapper<?> mapper) {
        RowMapperFactory factory = inferenceInterceptors.process(mapper);

        return this.register(factory);
    }

    /**
     * Register a row mapper for a given type.
     *
     * @param <T> the type
     * @param type the type to match, as described in {@link RowMapperFactory#of(Type, RowMapper)}.
     * @param mapper the row mapper
     * @return this
     */
    public <T> RowMappers register(GenericType<T> type, RowMapper<T> mapper) {
        return this.register(RowMapperFactory.of(type.getType(), mapper));
    }

    /**
     * Register a row mapper for a given type.
     *
     * @param type the type to match, as described in {@link RowMapperFactory#of(Type, RowMapper)}.
     * @param mapper the row mapper
     * @return this
     */
    public RowMappers register(Type type, RowMapper<?> mapper) {
        return this.register(RowMapperFactory.of(type, mapper));
    }

    /**
     * Register a row mapper factory.
     * <p>
     * Will be used with {@link Query#mapTo(Class)} for registered mappings.
     *
     * @param factory the row mapper factory
     * @return this
     */
    public RowMappers register(RowMapperFactory factory) {
        factories.add(0, factory);
        cache.clear();
        prefixedCache.clear();
        return this;
    }

    /**
     * Obtain a row mapper for the given type in the given context.
     *
     * @param <T> the type of the mapper to find
     * @param type the target type to map to
     * @return a RowMapper for the given type, or empty if no row mapper is registered for the given type.
     */
    @SuppressWarnings("unchecked")
    public <T> Optional<RowMapper<T>> findFor(Class<T> type) {
        RowMapper<T> mapper = (RowMapper<T>) findFor((Type) type).orElse(null);
        return Optional.ofNullable(mapper);
    }

    /**
     * Obtain a row mapper for the given type in the given context.
     *
     * @param <T> the type of the mapper to find
     * @param type the target type to map to
     * @return a RowMapper for the given type, or empty if no row mapper is registered for the given type.
     */
    @SuppressWarnings("unchecked")
    public <T> Optional<RowMapper<T>> findFor(GenericType<T> type) {
        RowMapper<T> mapper = (RowMapper<T>) findFor(type.getType()).orElse(null);
        return Optional.ofNullable(mapper);
    }

    /**
     * Obtain a row mapper for the given type in the given context.
     *
     * @param type the target type to map to
     * @return a RowMapper for the given type, or empty if no row mapper is registered for the given type.
     */
    public Optional<RowMapper<?>> findFor(Type type) {
        // ConcurrentHashMap can enter an infinite loop on nested computeIfAbsent calls.
        // Since row mappers can decorate other row mappers, we have to populate the cache the old fashioned way.
        // See https://bugs.openjdk.java.net/browse/JDK-8062841, https://bugs.openjdk.java.net/browse/JDK-8142175
        Optional<RowMapper<?>> cached = cache.get(type);

        if (cached != null) {
            return cached;
        }

        for (RowMapperFactory factory : factories) {
            Optional<RowMapper<?>> maybeMapper = factory.build(type, registry);
            RowMapper<?> mapper = maybeMapper.orElse(null);
            if (mapper != null) {
                mapper.init(registry);
                if (isCacheable(mapper)) {
                    cache.put(type, maybeMapper);
                }
                return maybeMapper;
            }
        }

        cache.put(type, Optional.empty());
        return Optional.empty();
    }

    /**
     * Obtain a row mapper for the given type that declares the given column name prefix.
     * <p>
     * A mapper that implements {@link PrefixedRowMapper} matches if its
     * {@link PrefixedRowMapper#getPrefix() declared prefix} is equal to the given prefix. The
     * comparison is an exact, case-sensitive string comparison. A mapper that does not declare a
     * prefix reads unprefixed columns, so it matches the empty prefix and no other, no matter what
     * type it maps.
     * <p>
     * The reflective mappers ({@code BeanMapper}, {@code ConstructorMapper}, {@code FieldMapper})
     * declare the prefix given at registration, or the empty string when registered without one.
     * <p>
     * Use this lookup to tell apart multiple mappers for the same type that read differently
     * prefixed column sets, for example when a query joins the same table twice. To look up a
     * mapper by type alone, use {@link #findFor(Type)}.
     *
     * @param type the target type to map to
     * @param prefix the column name prefix the mapper must declare, never null
     * @return a RowMapper for the given type and prefix, or empty if no matching row mapper is registered.
     */
    @Alpha
    @SuppressWarnings("java:S2789") // the cache stores empty Optionals for negative results, so null means "not cached yet"
    public Optional<RowMapper<?>> findFor(Type type, String prefix) {
        Objects.requireNonNull(prefix, "prefix; use findFor(Type) to look up a mapper by type alone");
        var key = new PrefixedMapperKey(type, prefix);
        Optional<RowMapper<?>> cached = prefixedCache.get(key);

        if (cached != null) {
            return cached;
        }

        for (RowMapperFactory factory : factories) {
            Optional<RowMapper<?>> maybeMapper = factory.build(type, registry);
            RowMapper<?> mapper = maybeMapper.orElse(null);
            if (mapper != null && declaresPrefix(mapper, prefix)) {
                mapper.init(registry);
                if (isCacheable(mapper)) {
                    prefixedCache.put(key, maybeMapper);
                }
                return maybeMapper;
            }
        }

        prefixedCache.put(key, Optional.empty());
        return Optional.empty();
    }

    /**
     * The mapper of a tuple depends on column names in the configuration, which can change after the lookup.
     */
    private static boolean isCacheable(RowMapper<?> mapper) {
        return !(mapper instanceof CompositeRowMapper);
    }

    private static boolean declaresPrefix(RowMapper<?> mapper, String prefix) {
        return mapper instanceof PrefixedRowMapper<?> prefixed ? prefix.equals(prefixed.getPrefix()) : prefix.isEmpty();
    }

    @Override
    public RowMappers createCopy() {
        return new RowMappers(this);
    }
}
