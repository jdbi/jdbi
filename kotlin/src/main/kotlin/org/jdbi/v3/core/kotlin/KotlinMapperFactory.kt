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
package org.jdbi.v3.core.kotlin

import org.jdbi.v3.core.config.ConfigRegistry
import org.jdbi.v3.core.generic.GenericTypes.getErasedType
import org.jdbi.v3.core.mapper.ColumnMappers
import org.jdbi.v3.core.mapper.NoSuchMapperException
import org.jdbi.v3.core.mapper.RowMapper
import org.jdbi.v3.core.mapper.RowMapperFactory
import org.jdbi.v3.core.mapper.RowMappers
import org.jdbi.v3.core.mapper.SingleColumnMapper
import org.jdbi.v3.core.statement.StatementContext
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType
import java.sql.ResultSet
import java.util.Optional

/**
 * This {@link RowMapperFactory} creates a new, generic {@link KotlinMapper} for every data class
 * used. By installing this factory, any Kotlin data class will have an automatic, implicit row mapper.
 *
 * While this sounds attractive, it does not support prefix mapping which leads to problems in more complex
 * scenarios.
 *
 * In general, registering explicit mappers using {@link Handle#registerRowMapper} is much preferred.
 */
class KotlinMapperFactory : RowMapperFactory {

    override fun build(type: Type, config: ConfigRegistry): Optional<RowMapper<*>> {
        val erasedType = getErasedType(type)

        if (erasedType == Pair::class.java) {
            return if (type is ParameterizedType) Optional.of(pairMapper(type, config)) else Optional.empty()
        }

        // TODO: Validate if we should only handle 'data' classes with the Kotlin mapper
        // Switching this might cause issues for users, might be better to do it for a major release
        // See https://github.com/jdbi/jdbi/issues/1218 for more info
        return if (erasedType.isKotlinClass() && !Enum::class.java.isAssignableFrom(erasedType)) {
            Optional.of(KotlinMapper(erasedType))
        } else {
            Optional.empty()
        }
    }

    private fun pairMapper(type: ParameterizedType, config: ConfigRegistry): RowMapper<*> {
        // Kotlin's covariant Pair<A, B> can appear as Pair<? extends A, ? extends B> in a GenericType.
        val (first, second) = type.actualTypeArguments.map {
            if (it is WildcardType && it.lowerBounds.isEmpty()) it.upperBounds.single() else it
        }
        val columns = config[ColumnMappers::class.java]
        fun columnMapper(element: Type) = try {
            columns.findFor(element).orElse(null)
        } catch (_: NoSuchMapperException) {
            // Optional<T> can have a row mapper even when its nested type has no column mapper.
            null
        }
        val firstColumn = columnMapper(first)
        val secondColumn = columnMapper(second)
        if (firstColumn != null && secondColumn != null) {
            return PairMapper(SingleColumnMapper(firstColumn, 1), SingleColumnMapper(secondColumn, 2))
        }

        val rows = config[RowMappers::class.java]
        fun rowMapper(element: Type) = rows.findFor(element).orElseThrow {
            NoSuchMapperException("Cannot map $type. Both elements need column mappers or both need row mappers.")
        }
        return PairMapper(rowMapper(first), rowMapper(second))
    }

    private class PairMapper(private val first: RowMapper<*>, private val second: RowMapper<*>) : RowMapper<Pair<Any?, Any?>> {
        override fun map(rs: ResultSet, ctx: StatementContext) = first.map(rs, ctx) to second.map(rs, ctx)

        override fun specialize(rs: ResultSet, ctx: StatementContext) = PairMapper(first.specialize(rs, ctx), second.specialize(rs, ctx))
    }
}
