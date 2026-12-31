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
package org.jdbi.v3.vavr;

import java.lang.reflect.Type;
import java.util.List;

import io.vavr.Tuple;
import io.vavr.Tuple1;
import io.vavr.Tuple2;
import io.vavr.Tuple3;
import io.vavr.Tuple4;
import io.vavr.Tuple5;
import io.vavr.Tuple6;
import io.vavr.Tuple7;
import io.vavr.Tuple8;
import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.internal.TupleMapper;
import org.jdbi.v3.core.internal.TupleRowMapperFactory;
import org.jdbi.v3.core.mapper.NoSuchMapperException;
import org.jdbi.v3.core.mapper.RowMapper;

class VavrTupleRowMapperFactory extends TupleRowMapperFactory {

    VavrTupleRowMapperFactory() {
        super(Tuple1.class, Tuple2.class, Tuple3.class, Tuple4.class, Tuple5.class, Tuple6.class, Tuple7.class, Tuple8.class);
    }

    @Override
    protected RowMapper<?> createMapper(List<RowMapper<?>> elementMappers) {
        return new TupleMapper<>(elementMappers, VavrTupleRowMapperFactory::createTuple);
    }

    @Override
    protected String columnName(ConfigRegistry config, int index, int arity) {
        TupleMappers columns = config.get(TupleMappers.class);
        if (arity == 2) {
            return index == 0 ? columns.getKeyColumn() : columns.getValueColumn();
        }
        return columns.getColumn(index + 1);
    }

    @Override
    protected boolean prefersRowMappers() {
        return false;
    }

    @Override
    protected NoSuchMapperException unmappable(Type tupleType, Type elementType, int index, String columnName) {
        if (columnName != null) {
            return new NoSuchMapperException("Cannot map element _%d of '%s' from column '%s'. Register a column mapper for '%s'. The TupleMappers config class sets the column."
                .formatted(index + 1, tupleType.getTypeName(), columnName, elementType.getTypeName()));
        }
        return new NoSuchMapperException("Cannot map element _%d of '%s'. Register a row mapper for '%s', or set the column of each element that has no row mapper with the TupleMappers config class."
            .formatted(index + 1, tupleType.getTypeName(), elementType.getTypeName()));
    }

    private static Tuple createTuple(Object... v) {
        return switch (v.length) {
            case 1 -> Tuple.of(v[0]);
            case 2 -> Tuple.of(v[0], v[1]);
            case 3 -> Tuple.of(v[0], v[1], v[2]);
            case 4 -> Tuple.of(v[0], v[1], v[2], v[3]);
            case 5 -> Tuple.of(v[0], v[1], v[2], v[3], v[4]);
            case 6 -> Tuple.of(v[0], v[1], v[2], v[3], v[4], v[5]);
            case 7 -> Tuple.of(v[0], v[1], v[2], v[3], v[4], v[5], v[6]);
            case 8 -> Tuple.of(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7]);
            default -> throw new IllegalArgumentException("Vavr has no tuple with " + v.length + " elements");
        };
    }
}
