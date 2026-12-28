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
package org.jdbi.v3.core.internal;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.generic.GenericTypes;
import org.jdbi.v3.core.mapper.ColumnMapper;
import org.jdbi.v3.core.mapper.ColumnMappers;
import org.jdbi.v3.core.mapper.NoSuchMapperException;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.mapper.RowMapperFactory;
import org.jdbi.v3.core.mapper.RowMappers;
import org.jdbi.v3.core.mapper.SingleColumnMapper;

/**
 * Maps a row to a tuple: a generic type whose type arguments are, in order, the types of its elements.
 * <p>
 * An element with a {@link #columnName column name} uses the column mapper of its type for that column. Without any
 * column name, a tuple that {@link #mapsByPosition() maps by position} reads each element that has a column mapper from
 * the column at the position of the element. All other elements use the row mapper of their type.
 * <p>
 * A row mapper can read any number of columns, so the position of an element after a row-mapped element does not identify
 * a column. Such an element needs a column name or a row mapper.
 * <p>
 * A nested tuple that maps by position starts at the first column. It cannot follow an element that already maps by
 * position.
 */
public abstract class TupleRowMapperFactory implements RowMapperFactory {
    private final Set<Class<?>> tupleTypes;

    /**
     * Creates a factory for the given types.
     *
     * @param tupleTypes the generic classes to map
     */
    protected TupleRowMapperFactory(Class<?>... tupleTypes) {
        this.tupleTypes = Set.of(tupleTypes);
    }

    /**
     * Creates the mapper for a tuple.
     *
     * @param elementMappers the mapper of each element
     * @return the mapper
     */
    protected abstract RowMapper<?> createMapper(List<RowMapper<?>> elementMappers);

    /**
     * Returns the configured column name of an element.
     *
     * @param config the configuration
     * @param index the 0-based index of the element
     * @param arity the number of elements in the tuple
     * @return the column name, or null if none is configured
     */
    protected String columnName(ConfigRegistry config, int index, int arity) {
        return null;
    }

    /**
     * Returns whether an element without a column name can use the column at its position.
     *
     * @return true to map by position
     */
    protected boolean mapsByPosition() {
        return true;
    }

    /**
     * Creates the exception for an element that no mapper applies to.
     *
     * @param tupleType the type of the tuple
     * @param elementType the type of the element
     * @param index the 0-based index of the element
     * @param columnName the configured column name of the element, or null
     * @return the exception
     */
    protected NoSuchMapperException unmappable(Type tupleType, Type elementType, int index, String columnName) {
        return new NoSuchMapperException("Cannot map element %d of '%s'. Register a row mapper for '%s', or register a column mapper for it and put the element before all elements that use a row mapper."
            .formatted(index + 1, tupleType.getTypeName(), elementType.getTypeName()));
    }

    @Override
    public final Optional<RowMapper<?>> build(Type type, ConfigRegistry config) {
        if (!(type instanceof ParameterizedType tupleType) || !tupleTypes.contains(GenericTypes.getErasedType(type))) {
            return Optional.empty();
        }

        List<Type> elementTypes = Stream.of(tupleType.getActualTypeArguments())
            .map(TupleRowMapperFactory::wildcardBound)
            .toList();
        String[] columnNames = IntStream.range(0, elementTypes.size())
            .mapToObj(i -> columnName(config, i, elementTypes.size()))
            .toArray(String[]::new);

        boolean byPosition = mapsByPosition() && Stream.of(columnNames).allMatch(Objects::isNull);
        boolean firstColumnUsed = false;
        RowMapper<?>[] mappers = new RowMapper<?>[columnNames.length];
        for (int i = 0; i < mappers.length; i++) {
            Type elementType = elementTypes.get(i);
            Optional<RowMapper<?>> mapper;
            if (columnNames[i] != null) {
                mapper = namedColumn(elementType, columnNames[i], config);
            } else {
                mapper = byPosition ? positionalColumn(elementType, i + 1, config) : Optional.empty();
                if (mapper.isEmpty()) {
                    byPosition = false;
                    mapper = config.get(RowMappers.class).findFor(elementType);
                }
            }
            if (mapper.isEmpty()) {
                throw unmappable(type, elementType, i, columnNames[i]);
            }
            mappers[i] = mapper.get();
            if (readsByPosition(mappers[i])) {
                if (firstColumnUsed && !(mappers[i] instanceof PositionalColumnMapper)) {
                    throw new NoSuchMapperException("Cannot map element %d of '%s'. The nested '%s' maps by position from the first column, which an earlier element already uses. Use one tuple without nesting, or register a row mapper for the nested type."
                        .formatted(i + 1, type.getTypeName(), elementType.getTypeName()));
                }
                firstColumnUsed = true;
            }
        }
        return Optional.of(createMapper(List.of(mappers)));
    }

    /**
     * The Kotlin compiler writes a type argument of a covariant type as a wildcard.
     */
    private static Type wildcardBound(Type type) {
        if (type instanceof WildcardType wildcard) {
            return wildcard.getLowerBounds().length == 0 ? wildcard.getUpperBounds()[0] : wildcard.getLowerBounds()[0];
        }
        return type;
    }

    private static boolean readsByPosition(RowMapper<?> mapper) {
        return mapper instanceof PositionalColumnMapper
            || mapper instanceof CompositeRowMapper<?> composite && composite.componentMappers().stream().anyMatch(TupleRowMapperFactory::readsByPosition);
    }

    private static Optional<RowMapper<?>> namedColumn(Type type, String columnName, ConfigRegistry config) {
        return config.get(ColumnMappers.class).findFor(type).map(mapper -> new SingleColumnMapper<>(mapper, columnName));
    }

    private static Optional<RowMapper<?>> positionalColumn(Type type, int columnNumber, ConfigRegistry config) {
        try {
            return config.get(ColumnMappers.class).findFor(type).map(mapper -> new PositionalColumnMapper<>(mapper, columnNumber));
        } catch (NoSuchMapperException e) {
            // the factory for Optional<T> throws if T has no column mapper, but T can have a row mapper
            return Optional.empty();
        }
    }

    private static final class PositionalColumnMapper<T> extends SingleColumnMapper<T> {
        PositionalColumnMapper(ColumnMapper<T> mapper, int columnNumber) {
            super(mapper, columnNumber);
        }
    }
}
