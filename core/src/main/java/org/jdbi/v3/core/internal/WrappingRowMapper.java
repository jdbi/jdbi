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
import java.util.List;
import java.util.function.Function;

import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;

/**
 * Wraps each result of another row mapper, for example in an {@link java.util.Optional}.
 *
 * @param mapper the mapper to delegate to
 * @param wrapper wraps a result, which can be null
 * @param <S> the type to wrap
 * @param <T> the mapped type
 */
public record WrappingRowMapper<S, T>(RowMapper<S> mapper, Function<? super S, ? extends T> wrapper) implements CompositeRowMapper<T> {
    @Override
    public T map(ResultSet rs, StatementContext ctx) throws SQLException {
        return wrapper.apply(mapper.map(rs, ctx));
    }

    @Override
    public RowMapper<T> specialize(ResultSet rs, StatementContext ctx) throws SQLException {
        return new WrappingRowMapper<>(mapper.specialize(rs, ctx), wrapper);
    }

    @Override
    public List<RowMapper<?>> componentMappers() {
        return List.of(mapper);
    }
}
