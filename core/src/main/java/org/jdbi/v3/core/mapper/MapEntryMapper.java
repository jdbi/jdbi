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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.AbstractMap;
import java.util.List;
import java.util.Map;

import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.internal.CompositeRowMapper;
import org.jdbi.v3.core.internal.TupleRowMapperFactory;
import org.jdbi.v3.core.statement.StatementContext;

import static java.lang.String.format;

/**
 * Maps rows to {@link Map.Entry Map.Entry&lt;K, V&gt;}, provided there are mappers registered for types K and V. This mapper is registered out of the box.
 *
 * @param <K> entry key type
 * @param <V> entry value type
 */
public class MapEntryMapper<K, V> implements RowMapper<Map.Entry<K, V>> {
    private final RowMapper<K> keyMapper;
    private final RowMapper<V> valueMapper;

    static RowMapperFactory factory() {
        return new Factory();
    }

    private MapEntryMapper(RowMapper<K> keyMapper, RowMapper<V> valueMapper) {
        this.keyMapper = keyMapper;
        this.valueMapper = valueMapper;
    }

    @Override
    public Map.Entry<K, V> map(ResultSet rs, StatementContext ctx) throws SQLException {
        return new AbstractMap.SimpleImmutableEntry<>(keyMapper.map(rs, ctx), valueMapper.map(rs, ctx));
    }

    @Override
    public RowMapper<Map.Entry<K, V>> specialize(ResultSet rs, StatementContext ctx) throws SQLException {
        return new MapEntryMapper<>(keyMapper.specialize(rs, ctx), valueMapper.specialize(rs, ctx));
    }

    private static final class CompositeEntryMapper<K, V> extends MapEntryMapper<K, V> implements CompositeRowMapper<Map.Entry<K, V>> {
        CompositeEntryMapper(RowMapper<K> keyMapper, RowMapper<V> valueMapper) {
            super(keyMapper, valueMapper);
        }

        @Override
        public List<RowMapper<?>> componentMappers() {
            return List.of(super.keyMapper, super.valueMapper);
        }
    }

    private static final class Factory extends TupleRowMapperFactory {
        Factory() {
            super(Map.Entry.class);
        }

        @Override
        protected RowMapper<?> createMapper(List<RowMapper<?>> elementMappers) {
            return new CompositeEntryMapper<>(elementMappers.get(0), elementMappers.get(1));
        }

        @Override
        protected String columnName(ConfigRegistry config, int index, int arity) {
            MapEntryMappers columns = config.get(MapEntryMappers.class);
            return index == 0 ? columns.getKeyColumn() : columns.getValueColumn();
        }

        @Override
        protected boolean prefersRowMappers() {
            return true;
        }

        @Override
        protected NoSuchMapperException unmappable(Type tupleType, Type elementType, int index, String columnName) {
            String element = index == 0 ? "key" : "value";
            return new NoSuchMapperException(columnName == null
                ? format("Map %1$s column is not declared (missing @%2$s annotation?) and no row mapper for %1$s type '%3$s' is registered!",
                    element, index == 0 ? "KeyColumn" : "ValueColumn", elementType)
                : format("Type '%s' for map %s column '%s' has no column mapper registered!", elementType, element, columnName));
        }
    }
}
