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
import java.util.Optional;
import java.util.function.BiPredicate;

import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.internal.RedundantWildcards;

/**
 * Factory interface used to produce row mappers.
 */
@FunctionalInterface
public interface RowMapperFactory {
    /**
     * Supplies a row mapper which will map result set rows to type if the factory supports it; empty otherwise.
     *
     * @param type   the target type to map to
     * @param config the config registry, for composition
     * @return a row mapper for the given type if this factory supports it; <code>Optional.empty()</code> otherwise.
     * @see RowMappers for composition
     */
    Optional<RowMapper<?>> build(Type type, ConfigRegistry config);

    /**
     * Create a RowMapperFactory from a given {@link RowMapper} that matches
     * a {@link Type}. A requested {@code ? extends B} also matches {@code B}. In the type arguments of a
     * container, which is a type that has a {@link org.jdbi.v3.core.collector.CollectorFactory}, the two match in both
     * directions, so {@code List<? extends B>} matches {@code List<B>}. A mapper for a container must return
     * an immutable object, or a new one that accepts every {@code B}, because the caller owns the result.
     *
     * @param type the type to match.
     * @param mapper the mapper to return
     *
     * @return the factory
     */
    static RowMapperFactory of(Type type, RowMapper<?> mapper) {
        BiPredicate<Type, ConfigRegistry> matches = RedundantWildcards.matcher(type);
        return (t, config) -> matches.test(t, config)
                ? Optional.of(mapper)
                : Optional.empty();
    }
}
