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
package org.jdbi.v3.core.kotlin.internal

import org.jdbi.v3.core.internal.TupleMapper
import org.jdbi.v3.core.internal.TupleRowMapperFactory
import org.jdbi.v3.core.mapper.RowMapper

/**
 * Maps rows to [Pair] and [Triple].
 */
internal class KotlinTupleMapperFactory : TupleRowMapperFactory(Pair::class.java, Triple::class.java) {
    override fun createMapper(elementMappers: List<RowMapper<*>>): RowMapper<*> = TupleMapper(elementMappers) { v ->
        if (v.size == 2) Pair(v[0], v[1]) else Triple(v[0], v[1], v[2])
    }
}
