Kotlin support for Jdbi SqlObject
=================================

This plugin adds both automatic parameter binding by name for Kotlin methods and
support for Kotlin default methods in SqlObjects.

The plugin binds primitive values and properties of Kotlin objects by parameter name.
For example, an `@SqlBatch` method with a `tablets: Collection<Tablet>` parameter can bind
`:tablets.retailer.name` and `:tablets.retailer.address.street` for each tablet without binding annotations.
Use `@BindBean` or `@BindPojo` for Java objects.

When reading rows, use `@Nested` on each nested constructor parameter.
For example, `@param:Nested("retailer") val retailer: Retailer` maps the column `retailer_name` to `retailer.name`.
If `Retailer` declares `@param:Nested("address") val address: Address`, the prefixes combine to map
`retailer_address_street` to `retailer.address.street`.

### Usage:

Install the plugin via:  `Jdbi.installPlugin(KotlinSqlObjectPlugin())`.
This plugin works together with core jdbi Kotlin plugin, `KotlinPlugin`, that adds ResultSet mapping to Kotlin classes.

An example from the test class:

```
    data class Thing(val id: Int, val name: String,
                     val nullable: String?,
                     val nullableDefaultedNull: String? = null,
                     val nullableDefaultedNotNull: String? = "not null",
                     val defaulted: String = "default value")

    interface ThingDao : SqlObject {
        @SqlUpdate("insert into something (id, name) values (:something.id, :something.name)")
        fun insert(something: Thing)

        @SqlQuery("select id, name from something")
        fun list(): List<Thing>

        @SqlQuery("select id, name, null as nullable, null as nullableDefaultedNull, null as nullableDefaultedNotNull, 'test' as defaulted from something")
        fun listWithNulls(): List<Thing>

        @SqlQuery("select id, name from something where id=:id")
        fun findById(id: Int): Thing
        
        fun insertAndFind(something: Thing): Thing {
            insert(something)
            return findById(something.id)
        }
    }

    @Test fun testDao() {
      val dao = db.jdbi.onDemand<ThingDao>()

      val brian = Thing(1, "Brian", null)
      val keith = Thing(2, "Keith", null)

      dao.insert(brian)
      dao.insert(keith)

      val rs = dao.list()

      assertEquals(2, rs.size.toLong())
      assertEquals(brian, rs[0])
      assertEquals(keith, rs[1])

      val foundThing = dao.findById(2)
      assertEquals(keith, foundThing)

      val rs2 = dao.listWithNulls()
      assertEquals(2, rs2.size.toLong())
      assertEquals(brian.copy(nullable = null, nullableDefaultedNull = null, nullableDefaultedNotNull = null, defaulted = "test"), rs2[0])
      assertEquals(keith.copy(nullable = null, nullableDefaultedNull = null, nullableDefaultedNotNull = null, defaulted = "test"), rs2[1])
    }
    
    @Test
    fun testDefaultMethod() {
        val dao = db.jdbi.onDemand<ThingDao>()
        val brian = Thing(1, "Brian", null)

        val found = dao.insertAndFind(brian)
        assertEquals(brian, found)

    }
```



