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
import org.jdbi.v3.core.generic.GenericType
import org.jdbi.v3.core.mapper.reflect.ColumnName
import org.jdbi.v3.testing.junit5.JdbiExtension
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

class KotlinMapEntryTest {

    @RegisterExtension
    @JvmField
    val h2Extension: JdbiExtension = JdbiExtension.h2().withPlugin(KotlinPlugin())

    @JvmInline
    value class UserId(@ColumnName("user_id") val value: Int)

    data class Order(val orderId: Int, val total: Int)

    interface Animal

    data class Dog(val name: String) : Animal

    @Test
    fun valueClassKeyUsesItsColumnName() {
        val orders = h2Extension.sharedHandle
            .createQuery("select 10 order_id, 7 user_id, 99 total")
            .collectInto(object : GenericType<Map<UserId, Order>>() {})

        assertThat(orders).isEqualTo(mapOf(UserId(7) to Order(10, 99)))
    }

    @Test
    fun simpleKeyUsesFirstColumn() {
        val orders = h2Extension.sharedHandle
            .createQuery("select 10 order_id, 99 total")
            .collectInto(object : GenericType<Map<Int, Order>>() {})

        assertThat(orders).isEqualTo(mapOf(10 to Order(10, 99)))
    }

    @Test
    fun openValueTypeUsesItsRowMapper() {
        val animals = h2Extension.sharedHandle
            .registerRowMapper(Animal::class.java) { rs, _ -> Dog(rs.getString("name")) }
            .createQuery("select 1 id, 'rex' name")
            .collectInto(object : GenericType<Map<Int, Animal>>() {})

        assertThat(animals).isEqualTo(mapOf(1 to Dog("rex")))
    }
}
