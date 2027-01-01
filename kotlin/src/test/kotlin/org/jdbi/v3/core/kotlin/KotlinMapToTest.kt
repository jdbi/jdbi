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

import org.assertj.core.api.Assertions.assertThat
import org.jdbi.v3.core.HandleCallback
import org.jdbi.v3.core.generic.GenericType
import org.jdbi.v3.core.generic.GenericTypes.getErasedType
import org.jdbi.v3.core.mapper.ColumnMapper
import org.jdbi.v3.core.mapper.RowMapper
import org.jdbi.v3.core.mapper.RowMapperFactory
import org.jdbi.v3.testing.junit5.JdbiExtension
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.util.Optional

class KotlinMapToTest {
    @RegisterExtension
    @JvmField
    val h2Extension: JdbiExtension = JdbiExtension.h2().withPlugin(KotlinPlugin())

    private val handle get() = h2Extension.sharedHandle

    class User
    class Order

    data class Id<T>(val value: Long)

    interface Shape

    data class Square(val size: Int) : Shape

    private inline fun <reified T : Any> queryInInlineLambda(sql: String): T = h2Extension.jdbi.withHandleUnchecked { it.createQuery(sql).mapTo<T>().one() }

    private inline fun <reified T : Any> queryInCallback(sql: String): T {
        val callback = HandleCallback<T, RuntimeException> { it.createQuery(sql).mapTo<T>().one() }
        return h2Extension.jdbi.withHandle(callback)
    }

    @Test
    fun keepsTypeOfReifiedCallerInLambda() {
        assertThat(queryInInlineLambda<String>("select 'Brian'")).isEqualTo("Brian")
        assertThat(queryInInlineLambda<List<String>>("select array['Brian']")).containsExactly("Brian")
        assertThat(queryInCallback<String>("select 'Brian'")).isEqualTo("Brian")
        assertThat(queryInCallback<List<String>>("select array['Brian']")).containsExactly("Brian")
    }

    @Test
    fun mapsListOfInterfaceWithElementMapper() {
        handle.registerColumnMapper(Shape::class.java, ColumnMapper { rs, column, _ -> Square(rs.getInt(column)) })

        assertThat(handle.createQuery("select array[2]").mapTo<List<Shape>>().one()).containsExactly(Square(2))
    }

    @Test
    fun mapsListFromArray() {
        val names = handle.createQuery("select array['Brian', 'Keith']").mapTo<List<String>>().one()

        assertThat(names).containsExactly("Brian", "Keith")
    }

    @Test
    fun mapsOptional() {
        val names = handle.createQuery("select name from (values (1, 'Brian'), (2, null)) as t(id, name) order by id")
            .mapTo<Optional<String>>()
            .list()

        assertThat(names).containsExactly(Optional.of("Brian"), Optional.empty())
    }

    @Test
    fun mapsNullToNullForBoxedType() {
        assertThat(handle.createQuery("select cast(null as int)").mapTo<Int>().list()).containsOnlyNulls()
    }

    @Test
    fun usesMapperOfFullType() {
        handle.registerRowMapper(object : GenericType<Id<User>>() {}) { rs, _ -> Id(rs.getLong(1) + 100) }

        assertThat(handle.createQuery("select 7 as \"value\"").mapTo<Id<User>>().one()).isEqualTo(Id<User>(107))
        assertThat(handle.createQuery("select 7 as \"value\"").mapTo<Id<Order>>().one()).isEqualTo(Id<Order>(7))
    }

    @Test
    fun usesMapperOfRawClassOnlyForKClass() {
        handle.registerRowMapper(Id::class.java) { rs, _ -> Id<Any>(rs.getLong(1) + 100) }

        assertThat(handle.createQuery("select 7 as \"value\"").mapTo(Id::class).one()).isEqualTo(Id<Any>(107))
        assertThat(handle.createQuery("select 7 as \"value\"").mapTo<Id<User>>().one()).isEqualTo(Id<User>(7))
    }

    @Test
    fun usesFactoryThatComparesErasedType() {
        val idMapper = RowMapper { rs, _ -> Id<Any>(rs.getLong("id")) }
        handle.registerRowMapper(
            RowMapperFactory { type, _ ->
                if (getErasedType(type) == Id::class.java) Optional.of(idMapper) else Optional.empty()
            }
        )

        assertThat(handle.createQuery("select 7 as id").mapTo<Id<User>>().one()).isEqualTo(Id<User>(7))
        assertThat(handle.createQuery("select 8 as id").mapTo<Id<Order>>().one()).isEqualTo(Id<Order>(8))
    }
}
