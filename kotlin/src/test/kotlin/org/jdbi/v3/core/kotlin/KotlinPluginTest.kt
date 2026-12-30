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
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.jdbi.v3.core.Jdbi
import org.jdbi.v3.core.extension.ExtensionCallback
import org.jdbi.v3.core.extension.ExtensionConsumer
import org.jdbi.v3.core.generic.GenericType
import org.jdbi.v3.core.mapper.NoSuchMapperException
import org.jdbi.v3.sqlobject.SqlObjectPlugin
import org.jdbi.v3.sqlobject.customizer.Bind
import org.jdbi.v3.sqlobject.statement.SqlQuery
import org.jdbi.v3.testing.junit5.JdbiExtension
import org.jdbi.v3.testing.junit5.internal.JdbiExtensionInitializers
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal
import java.util.Optional
import kotlin.test.assertEquals

class KotlinPluginTest {
    @RegisterExtension
    @JvmField
    val h2Extension: JdbiExtension = JdbiExtension.h2().withPlugins(KotlinPlugin(), SqlObjectPlugin()).withInitializer(JdbiExtensionInitializers.something())

    data class Thing(
        val id: Int,
        val name: String,
        val nullable: String?,
        val nullableDefaultedNull: String? = null,
        val nullableDefaultedNotNull: String? = "not null",
        val defaulted: String = "default value"
    )

    data class Name(val name: String)

    @JvmInline
    value class Label(val value: String)

    interface ThingDao {
        @SqlQuery("select id, name from something where id = :id")
        fun getById(@Bind("id") id: Int): Thing

        @SqlQuery("select id, name from something where id = :id")
        fun getPair(@Bind("id") id: Int): Pair<Int, String>
    }

    val brian = Thing(1, "Brian", null)
    val keith = Thing(2, "Keith", null)

    @BeforeEach
    fun setUp() {
        val upd = h2Extension.sharedHandle.prepareBatch("insert into something (id, name) values (:id, :name)")
        listOf(brian, keith).forEach {
            upd.bindBean(it).add()
        }
        upd.execute()
    }

    @Test
    fun mapsPairByColumnPosition() {
        val pairs = h2Extension.sharedHandle.createQuery("select name, id from something order by id")
            .mapTo<Pair<String, Int>>()
            .list()

        assertThat(pairs).containsExactly("Brian" to 1, "Keith" to 2)
    }

    @Test
    fun mapsPairWithTwoRowMappers() {
        val pair = h2Extension.sharedHandle.createQuery("select id, name from something where id = 1")
            .mapTo(object : GenericType<Pair<Thing, Name>>() {})
            .one()

        assertThat(pair).isEqualTo(brian to Name(brian.name))
    }

    @Test
    fun mapsPairWithOptionalRow() {
        val pair = h2Extension.sharedHandle.createQuery("select id, name from something where id = 1")
            .mapTo<Pair<Optional<Thing>, Name>>()
            .one()

        assertThat(pair).isEqualTo(Optional.of(brian) to Name(brian.name))
    }

    @Test
    fun mapsPairFromSqlObject() {
        val dao = h2Extension.sharedHandle.attach(ThingDao::class.java)

        assertThat(dao.getPair(keith.id)).isEqualTo(keith.id to keith.name)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun usesRegisteredPairMapper(installMapperFactory: Boolean) {
        val jdbi = Jdbi.create(h2Extension.url).installPlugin(KotlinPlugin(installKotlinMapperFactory = installMapperFactory))
        jdbi.open().use { handle ->
            val pair = handle.createQuery("select id, name from something where id = 1")
                .registerRowMapper(object : GenericType<Pair<String, Int>>() {}) { rs, _ -> rs.getString("name") to rs.getInt("id") }
                .mapTo<Pair<String, Int>>()
                .one()

            assertThat(pair).isEqualTo("Brian" to 1)
        }
    }

    @Test
    fun mapsPairWithValueClass() {
        val pair = h2Extension.sharedHandle.createQuery("select name, id from something where id = 1")
            .mapTo(object : GenericType<Pair<Label, Int>>() {})
            .one()

        assertThat(pair).isEqualTo(Label("Brian") to 1)
    }

    @Test
    fun mapsPairUsingCustomColumnMapper() {
        val pair = h2Extension.sharedHandle.createQuery("select id, id from something where id = 1")
            .registerColumnMapper(BigDecimal::class.java) { rs, column, _ -> rs.getBigDecimal(column) + BigDecimal(100) }
            .mapTo<Pair<BigDecimal, Int>>()
            .one()

        assertThat(pair).isEqualTo(BigDecimal(101) to 1)
    }

    @Test
    fun mapsPairOfValueClassAndDataClass() {
        val pair = h2Extension.sharedHandle.createQuery("select 'label', id, name from something where id = 1")
            .mapTo<Pair<Label, Thing>>()
            .one()

        assertThat(pair).isEqualTo(Label("label") to brian)
    }

    @Test
    fun rejectsColumnAfterDataClass() {
        val query = h2Extension.sharedHandle.createQuery("select id, name, 'label' from something where id = 1")

        assertThatThrownBy { query.mapTo<Pair<Thing, String>>().one() }
            .isInstanceOf(NoSuchMapperException::class.java)
            .hasMessageContaining("Cannot map element 2 of")
    }

    @Test
    fun rejectsNestedPairAfterColumn() {
        val query = h2Extension.sharedHandle.createQuery("select 1, 2, 3")

        assertThatThrownBy { query.mapTo<Pair<Int, Pair<Int, Int>>>().one() }
            .isInstanceOf(NoSuchMapperException::class.java)
            .hasMessageContaining("maps by position from the first column")
    }

    @Test
    fun mapsTriple() {
        val triple = h2Extension.sharedHandle.createQuery("select 'label', 5, id, name from something where id = 1")
            .mapTo<Triple<String, Int, Thing>>()
            .one()

        assertThat(triple).isEqualTo(Triple("label", 5, brian))
    }

    @Test
    fun mapsPairWithNull() {
        val pair = h2Extension.sharedHandle.createQuery("select name, cast(null as int) from something where id = 1")
            .mapTo<Pair<String, Int?>>()
            .one()

        assertThat(pair).isEqualTo("Brian" to null)
    }

    @Test
    fun testFindById() {
        val qry = h2Extension.sharedHandle.createQuery("select id, name from something where id = :id")
        val things: List<Thing> = qry.bind("id", brian.id).mapTo<Thing>().list()
        assertEquals(1, things.size)
        assertEquals(brian, things[0])
    }

    @Test
    fun testFindByIdWithNulls() {
        val qry = h2Extension.sharedHandle.createQuery(
            "select " +
                "id, " +
                "name, " +
                "null as nullable, " +
                "null as nullableDefaultedNull, " +
                "null as nullableDefaultedNotNull, " +
                "'test' as defaulted " +
                "from something where id = :id"
        )
        val things: List<Thing> = qry.bind("id", brian.id).mapTo<Thing>().list()
        assertEquals(1, things.size)
        assertEquals(brian.copy(nullableDefaultedNotNull = null, defaulted = "test"), things[0])
    }

    @Test
    fun testFindAll() {
        val qryAll = h2Extension.sharedHandle.createQuery("select id, name from something")
        qryAll.mapTo<Thing>().useSequence {
            assertEquals(keith, it.drop(1).first())
        }
    }

    @Test
    fun testWithExtensionKClass() {
        val result = h2Extension.jdbi.withExtension(
            ThingDao::class,
            ExtensionCallback<Thing, ThingDao, RuntimeException> { extension ->
                extension.getById(brian.id)
            }
        )

        assertEquals(result, brian)
    }

    @Test
    fun testUseExtensionKClass() {
        h2Extension.jdbi.useExtension(
            ThingDao::class,
            ExtensionConsumer<ThingDao, RuntimeException> { extension ->
                val result = extension.getById(brian.id)
                assertEquals(result, brian)
            }
        )
    }
}
