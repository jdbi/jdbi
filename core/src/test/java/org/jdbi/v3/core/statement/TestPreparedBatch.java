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
package org.jdbi.v3.core.statement;

import java.beans.ConstructorProperties;
import java.lang.reflect.Type;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.common.collect.ImmutableMap;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Something;
import org.jdbi.v3.core.argument.Argument;
import org.jdbi.v3.core.argument.ArgumentFactory;
import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.junit5.H2DatabaseExtension;
import org.jdbi.v3.core.mapper.ColumnMapper;
import org.jdbi.v3.core.mapper.reflect.ConstructorMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.assertj.core.api.Assertions.tuple;

public class TestPreparedBatch {

    @RegisterExtension
    public H2DatabaseExtension h2Extension = H2DatabaseExtension.instance().withInitializer(H2DatabaseExtension.SOMETHING_INITIALIZER);

    @Test
    public void emptyBatch() {
        Handle h = h2Extension.getSharedHandle();

        final PreparedBatch batch = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        assertThat(batch.execute()).isEmpty();
        assertThat(batch.getContext().isClean()).isTrue();
    }

    @Test
    public void testBindBatch() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        b.bind("id", 1).bind("name", "Eric").add();
        b.bind("id", 2).bind("name", "Brian").add();
        b.bind("id", 3).bind("name", "Keith").add();
        b.execute();

        List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r).hasSize(3);
        assertThat(r.get(2).getName()).isEqualTo("Keith");
    }

    @Test
    public void testBigishBatch() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        int count = 100;
        for (int i = 0; i < count; ++i) {
            b.bind("id", i).bind("name", "A Name").add();

        }
        b.execute();

        int rowCount = h.createQuery("select count(id) from something").mapTo(int.class).one();

        assertThat(rowCount).isEqualTo(count);
    }

    @Test
    public void testBindProperties() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (?, ?)");

        b.add(0, "Keith");
        b.add(1, "Eric");
        b.add(2, "Brian");

        b.execute();

        List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r).hasSize(3);
        assertThat(r.get(2).getName()).isEqualTo("Brian");
    }

    @Test
    public void testBindMaps() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        b.add(ImmutableMap.of("id", 0, "name", "Keith"));
        b.add(ImmutableMap.of("id", 1, "name", "Eric"));
        b.add(ImmutableMap.of("id", 2, "name", "Brian"));

        b.execute();

        List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r)
            .extracting(Something::getName)
            .containsExactly("Keith", "Eric", "Brian");
    }

    @Test
    public void testMixedModeBatch() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        Map<String, Object> one = ImmutableMap.of("id", 0);
        b.bind("name", "Keith").add(one);
        b.execute();

        List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r).extracting(Something::getName).containsExactly("Keith");
    }

    @Test
    public void testPositionalBinding() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (?, ?)");

        b.bind(0, 0).bind(1, "Keith").add().execute();

        List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r).extracting(Something::getName).containsExactly("Keith");
    }

    @Test
    public void testForgotFinalAdd() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        b.bind("id", 1);
        b.bind("name", "Jeff");
        b.add();

        b.bind("id", 2);
        b.bind("name", "Tom");
        // forgot to add() here but we fix it up

        b.execute();

        assertThat(h.createQuery("select name from something order by id").mapTo(String.class).list())
                .containsExactly("Jeff", "Tom");
    }

    @Test
    public void testContextGetsBinding() {
        Handle h = h2Extension.getSharedHandle();

        try {
            h.prepareBatch("insert into something (id, name) values (:id, :name)")
                .bind("id", 0)
                .bind("name", "alice")
                .add()
                .bind("id", 0)
                .bind("name", "bob")
                .add()
                .execute();
            fail("expected exception");
        } catch (UnableToExecuteStatementException e) {
            final StatementContext ctx = e.getStatementContext();
            assertThat(ctx.getBinding().findForName("name", ctx).toString()).contains("bob");
        }
    }

    @Test
    public void testMultipleExecuteBindBean() {
        Handle h = h2Extension.getSharedHandle();

        final PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        b.bindBean(new Something(1, "Eric")).add();
        b.bindBean(new Something(2, "Brian")).add();
        b.execute();

        // bindings should be cleared after execute()

        b.bindBean(new Something(3, "Keith")).add();
        b.execute();

        final List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r).extracting(Something::getId, Something::getName)
                .containsExactly(tuple(1, "Eric"), tuple(2, "Brian"), tuple(3, "Keith"));
    }

    @Test
    public void testMultipleExecuteBind() {
        Handle h = h2Extension.getSharedHandle();

        final PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        b.bind("id", 1).bind("name", "Eric").add();
        b.bind("id", 2).bind("name", "Brian").add();
        b.execute();

        // bindings should be cleared after execute()

        b.bind("id", 3).bind("name", "Keith").add();
        b.execute();

        final List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r).extracting(Something::getId, Something::getName)
                .containsExactly(tuple(1, "Eric"), tuple(2, "Brian"), tuple(3, "Keith"));
    }

    @Test
    public void testTemplateFailureKeepsBindings() {
        Handle h = h2Extension.getSharedHandle();

        final PreparedBatch b = h.prepareBatch("insert into <table> (id, name) values (:id, :name)");

        b.bind("id", 1).bind("name", "Eric").add();
        b.bind("id", 2).bind("name", "Brian").add();
        assertThatThrownBy(b::execute).isInstanceOf(UnableToCreateStatementException.class);
        assertThat(b.size()).isEqualTo(2);

        assertThat(b.define("table", "something").execute()).containsExactly(1, 1);

        final List<Something> r = h.createQuery("select * from something order by id").mapToBean(Something.class).list();
        assertThat(r).extracting(Something::getId, Something::getName)
                .containsExactly(tuple(1, "Eric"), tuple(2, "Brian"));
    }

    @Test
    public void testMultipleExecuteBindFields() {
        Handle h = h2Extension.getSharedHandle();

        h.registerRowMapper(ConstructorMapper.factory(PublicSomething.class));
        final PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        b.bindFields(new PublicSomething(1, "Eric")).add();
        b.bindFields(new PublicSomething(2, "Brian")).add();
        b.execute();

        // bindings should be cleared after execute()

        b.bindFields(new PublicSomething(3, "Keith")).add();
        b.execute();

        final List<PublicSomething> r = h.createQuery("select * from something order by id").mapTo(PublicSomething.class).list();
        assertThat(r).extracting(s -> s.id, s -> s.name).containsExactly(tuple(1, "Eric"), tuple(2, "Brian"), tuple(3, "Keith"));
    }

    @Test
    public void testNestedNotPrepareable() {
        Handle h = h2Extension.getSharedHandle();

        h.registerArgument(new WrappedIntArgumentFactory());
        h.registerRowMapper(ConstructorMapper.factory(WrappedIntPublicSomething.class));
        h.registerColumnMapper(new WrappedIntColumnMapperFactory());
        final PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");

        b.bindFields(new WrappedIntPublicSomething(new WrappedInt(2), "Sally")).add();
        b.bindFields(new WrappedIntPublicSomething(new WrappedInt(3), "Erica")).add();
        b.execute();

        final List<WrappedIntPublicSomething> r = h.createQuery("select * from something order by id").mapTo(WrappedIntPublicSomething.class).list();
        assertThat(r).extracting(s -> s.id, s -> s.name).containsExactly(tuple(new WrappedInt(2), "Sally"), tuple(new WrappedInt(3), "Erica"));
    }

    @Test
    public void testBindNull() {
        Handle handle = h2Extension.getSharedHandle();
        handle.execute("CREATE TABLE record (b bool)");
        assertThat(handle.prepareBatch("INSERT INTO record (b) VALUES (:bVal)")
            .bind("bVal", false).add()
            .bindNull("bVal", Types.BOOLEAN).add()
            .bindByType("bVal", null, boolean.class).add()
            .execute()).containsExactly(1, 1, 1);
    }

    /**
     * Regression for #1968: a null in the first batch row must not lock the
     * argument type of that parameter to {@code Object} for all following rows.
     */
    @Test
    public void testBindNullInFirstRowThenEnum() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        b.bind("id", 1).bind("name", (Object) null).add();
        b.bind("id", 2).bind("name", BatchEnum.OTHER).add();
        assertThat(b.execute()).containsExactly(1, 1);

        assertThat(h.createQuery("select name from something order by id").mapTo(String.class).list())
            .containsExactly(null, "OTHER");
    }

    /**
     * Regression for #1968: rows of a batch may bind different value types for the same parameter.
     */
    @Test
    public void testBindMapsWithNonUniformTypes() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        b.add(ImmutableMap.of("id", 1, "name", 1));
        b.add(ImmutableMap.of("id", 2, "name", "two"));
        b.add(ImmutableMap.of("id", 3, "name", BatchEnum.OTHER));
        assertThat(b.execute()).containsExactly(1, 1, 1);

        assertThat(h.createQuery("select name from something order by id").mapTo(String.class).list())
            .containsExactly("1", "two", "OTHER");
    }

    /**
     * Regression for #2078: binding a null first must not prevent binding values afterwards.
     */
    @Test
    public void testBindNullThenValue() {
        Handle handle = h2Extension.getSharedHandle();
        handle.execute("CREATE TABLE record (id int, b bool)");
        assertThat(handle.prepareBatch("INSERT INTO record (id, b) VALUES (:id, :bVal)")
            .bind("id", 1).bindNull("bVal", Types.BOOLEAN).add()
            .bind("id", 2).bind("bVal", false).add()
            .bind("id", 3).bindByType("bVal", null, boolean.class).add()
            .execute()).containsExactly(1, 1, 1);

        assertThat(handle.createQuery("SELECT b FROM record ORDER BY id").mapTo(Boolean.class).list())
            .containsExactly(null, false, null);
    }

    @Test
    public void testBindByTypeWithDifferentTypes() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        b.bind("id", 1).bindByType("name", 1, Integer.class).add();
        b.bind("id", 2).bindByType("name", "two", String.class).add();
        b.bind("id", 3).bindByType("name", 3, Integer.class).add();
        assertThat(b.execute()).containsExactly(1, 1, 1);

        assertThat(h.createQuery("select name from something order by id").mapTo(String.class).list())
            .containsExactly("1", "two", "3");
    }

    public enum BatchEnum {
        OTHER
    }

    /**
     * Regression for #2974: PreparedBatch bindBean with mixed subclasses must not NPE
     * when the prepared binder was built from the first row's runtime type.
     */
    @Test
    public void testBindBeanMixedSubclasses() {
        Handle h = h2Extension.getSharedHandle();

        BaseBean subclass = new SubBean();
        subclass.setId(1);
        subclass.setName("sub");

        BaseBean base = new BaseBean();
        base.setId(2);
        base.setName("base");

        // Subclass first so the prepared binder is keyed on SubBean; base second triggers the bug
        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        b.bindBean(subclass).add();
        b.bindBean(base).add();
        b.execute();

        // Opposite order as well
        BaseBean base2 = new BaseBean();
        base2.setId(3);
        base2.setName("base2");
        BaseBean subclass2 = new SubBean();
        subclass2.setId(4);
        subclass2.setName("sub2");

        PreparedBatch b2 = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        b2.bindBean(base2).add();
        b2.bindBean(subclass2).add();
        b2.execute();

        List<Something> rows = h.createQuery("select * from something order by id")
            .mapToBean(Something.class)
            .list();
        assertThat(rows).extracting(Something::getId, Something::getName)
            .containsExactly(
                tuple(1, "sub"),
                tuple(2, "base"),
                tuple(3, "base2"),
                tuple(4, "sub2"));
    }

    @Test
    public void testBindFieldsMixedSubclasses() {
        Handle h = h2Extension.getSharedHandle();
        h.registerRowMapper(ConstructorMapper.factory(PublicSomething.class));

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        b.bindFields(new PublicSubSomething(1, "sub")).add();
        b.bindFields(new PublicSomething(2, "base")).add();
        b.execute();

        List<PublicSomething> rows = h.createQuery("select * from something order by id")
            .mapTo(PublicSomething.class)
            .list();
        assertThat(rows).extracting("id", "name")
            .containsExactly(tuple(1, "sub"), tuple(2, "base"));
    }

    @Test
    public void testBindMethodsMixedSubclasses() {
        Handle h = h2Extension.getSharedHandle();

        PreparedBatch b = h.prepareBatch("insert into something (id, name) values (:id, :name)");
        b.bindMethods(new SubMethodSomething(1, "sub")).add();
        b.bindMethods(new MethodSomething(2, "base")).add();
        b.execute();

        List<Something> rows = h.createQuery("select * from something order by id")
            .mapToBean(Something.class)
            .list();
        assertThat(rows).extracting(Something::getId, Something::getName)
            .containsExactly(tuple(1, "sub"), tuple(2, "base"));
    }

    public static class BaseBean {
        private int id;
        private String name;

        public int getId() {
            return id;
        }

        public void setId(int id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }

    public static class SubBean extends BaseBean {
        // empty subclass — same bean properties, different runtime class
    }

    public static class PublicSubSomething extends PublicSomething {
        public PublicSubSomething(Integer id, String name) {
            super(id, name);
        }
    }

    public static class MethodSomething {
        private final int id;
        private final String name;

        public MethodSomething(int id, String name) {
            this.id = id;
            this.name = name;
        }

        public int id() {
            return id;
        }

        public String name() {
            return name;
        }
    }

    public static class SubMethodSomething extends MethodSomething {
        public SubMethodSomething(int id, String name) {
            super(id, name);
        }
    }

    public static class PublicSomething {
        public int id;
        public String name;

        @ConstructorProperties({"id", "name"})
        public PublicSomething(Integer id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static class WrappedIntPublicSomething {
        public WrappedInt id;
        public String name;

        @ConstructorProperties({"id", "name"})
        public WrappedIntPublicSomething(WrappedInt id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static class WrappedInt {
        final int i;

        public WrappedInt(final int i) {
            this.i = i;
        }

        @Override
        public int hashCode() {
            return i;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj == null) {
                return false;
            }
            if (getClass() != obj.getClass()) {
                return false;
            }
            WrappedInt other = (WrappedInt) obj;
            return i == other.i;
        }
    }

    public static class WrappedIntArgumentFactory implements ArgumentFactory {
        @Override
        public Optional<Argument> build(Type type, Object value, ConfigRegistry config) {
            return type == WrappedInt.class
                    ? Optional.of((p, s, c) -> s.setInt(p, ((WrappedInt) value).i))
                    : Optional.empty();
        }
    }

    public static class WrappedIntColumnMapperFactory implements ColumnMapper<WrappedInt> {
        @Override
        public WrappedInt map(ResultSet r, int columnNumber, StatementContext ctx) throws SQLException {
            return new WrappedInt(r.getInt(columnNumber));
        }
    }
}
