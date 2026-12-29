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
package org.jdbi.v3.postgres;

import java.lang.reflect.Type;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.mapper.ColumnMapper;
import org.jdbi.v3.core.mapper.ColumnMapperFactory;
import org.jdbi.v3.core.mapper.ColumnMappers;
import org.jdbi.v3.core.result.internal.CallableStatementResultSet;
import org.jdbi.v3.core.statement.StatementContext;
import org.jdbi.v3.json.EncodedJson;
import org.postgresql.util.PGobject;

/**
 * Reads JSON text with the column mapper for {@code String}, except for a {@code json} or {@code jsonb} output
 * parameter, because the driver rejects {@code getString} for it.
 */
@EncodedJson
class JsonColumnMapperFactory implements ColumnMapperFactory {
    @Override
    public Optional<ColumnMapper<?>> build(Type type, ConfigRegistry config) {
        if (type != String.class) {
            return Optional.empty();
        }
        return config.get(ColumnMappers.class).findFor(String.class)
            .map(stringMapper -> (r, i, ctx) -> r instanceof CallableStatementResultSet
                ? readOutParameter(r, i, ctx, stringMapper)
                : stringMapper.map(r, i, ctx));
    }

    private static String readOutParameter(ResultSet r, int i, StatementContext ctx, ColumnMapper<String> stringMapper) throws SQLException {
        Object value = r.getObject(i);
        if (value == null) {
            return null;
        }
        return value instanceof PGobject json ? json.getValue() : stringMapper.map(r, i, ctx);
    }
}
