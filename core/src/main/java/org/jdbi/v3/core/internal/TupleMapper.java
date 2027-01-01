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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;

/**
 * Maps each element of a tuple from the same row.
 *
 * @param <T> the tuple type
 */
public final class TupleMapper<T> implements CompositeRowMapper<T> {
    private final List<RowMapper<?>> elementMappers;
    private final Function<Object[], T> constructor;

    /**
     * Creates a mapper.
     *
     * @param elementMappers the mapper of each element
     * @param constructor creates the tuple from the values of its elements
     */
    public TupleMapper(List<RowMapper<?>> elementMappers, Function<Object[], T> constructor) {
        this.elementMappers = List.copyOf(elementMappers);
        this.constructor = constructor;
    }

    @Override
    public List<RowMapper<?>> componentMappers() {
        return elementMappers;
    }

    @Override
    public T map(ResultSet rs, StatementContext ctx) throws SQLException {
        Object[] values = new Object[elementMappers.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = elementMappers.get(i).map(rs, ctx);
        }
        return constructor.apply(values);
    }

    @Override
    public RowMapper<T> specialize(ResultSet rs, StatementContext ctx) throws SQLException {
        List<RowMapper<?>> specialized = new ArrayList<>(elementMappers.size());
        for (RowMapper<?> mapper : elementMappers) {
            specialized.add(mapper.specialize(rs, ctx));
        }
        return new TupleMapper<>(specialized, constructor);
    }
}
