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
package org.jdbi.v3.core.argument;

import java.beans.IntrospectionException;
import java.beans.PropertyDescriptor;
import java.beans.SimpleBeanInfo;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.google.common.collect.ImmutableMap;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.junit5.H2DatabaseExtension;
import org.jdbi.v3.core.mapper.reflect.internal.BeanPropertiesFactory;
import org.jdbi.v3.core.qualifier.NVarchar;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TestBindBeanInheritedProperties {

    @RegisterExtension
    public H2DatabaseExtension h2Extension = H2DatabaseExtension.instance();

    private Handle handle;

    @BeforeEach
    public void setUp() {
        handle = h2Extension.getSharedHandle();
        handle.execute("create table entry (id int, name varchar)");
    }

    static Stream<Map<Integer, String>> maps() {
        return Stream.of(
                Map.of(1, "a", 2, "b"),
                new HashMap<>(Map.of(1, "a", 2, "b")),
                new TreeMap<>(Map.of(1, "a", 2, "b")),
                ImmutableMap.of(1, "a", 2, "b"));
    }

    @ParameterizedTest
    @MethodSource("maps")
    public void bindsMapEntry(Map<Integer, String> map) {
        for (Map.Entry<Integer, String> entry : map.entrySet()) {
            handle.createUpdate("insert into entry (id, name) values (:e.key, :e.value)").bindBean("e", entry).execute();
        }
        assertThat(names()).containsExactly("a", "b");
    }

    @ParameterizedTest
    @MethodSource("maps")
    public void bindsMapEntryBatch(Map<Integer, String> map) {
        insertBatch(map.entrySet());
        assertThat(names()).containsExactly("a", "b");
    }

    @Test
    public void bindsBatchOfMixedEntryClasses() {
        List<Map.Entry<Integer, String>> entries = new ArrayList<>(Map.of(1, "a").entrySet());
        entries.add(new AbstractMap.SimpleEntry<>(2, "b"));
        entries.addAll(new HashMap<>(Map.of(3, "c")).entrySet());
        insertBatch(entries);
        assertThat(names()).containsExactly("a", "b", "c");
    }

    @Test
    public void bindsPropertyOfInterface() {
        assertThat(bindName(new Opaque())).isEqualTo("opaque");
    }

    @Test
    public void mostSpecificInterfaceProvidesProperty() {
        assertThat(nameType(Opaque.class)).isEqualTo(QualifiedType.of(String.class).with(NVarchar.class));
    }

    @Test
    public void ownPropertyTakesPrecedence() {
        assertThat(nameType(Named.class)).isEqualTo(QualifiedType.of(CharSequence.class));
        assertThat(nameType(Nicknamed.class)).isEqualTo(QualifiedType.of(String.class).with(NVarchar.class));
    }

    @Test
    public void superclassTakesPrecedenceOverInterface() {
        assertThat(nameType(OpaqueChild.class)).isEqualTo(QualifiedType.of(StringBuilder.class));
    }

    @Test
    public void inheritedGetterReplacesPropertyWithoutGetter() {
        assertThat(bindName(new SetterOnly())).isEqualTo("setter only");
    }

    @Test
    public void bindsPropertyOfInterfaceWhenClassIsRejected() {
        assertThat(bindName(new Rejected())).isEqualTo("rejected");
    }

    @Test
    @DisabledInNativeImage // a native image does not find the BeanInfo
    public void reportsRejectedClassWithoutProperties() {
        assertThatThrownBy(() -> bindName(new RejectedWithoutInterface()))
                .isInstanceOf(MissingReflectionRegistrationError.class)
                .hasMessage("rejected");
    }

    @Test
    @DisabledInNativeImage // a native image does not find the BeanInfo
    public void reportsOtherLinkageErrorDespiteInterface() {
        assertThatThrownBy(() -> bindName(new Broken()))
                .isInstanceOf(NoClassDefFoundError.class)
                .hasMessage("broken");
    }

    private String bindName(Object bean) {
        return handle.createQuery("select :name").bindBean(bean).mapTo(String.class).one();
    }

    private static QualifiedType<?> nameType(Class<?> beanClass) {
        return BeanPropertiesFactory.argumentPropertiesFor(beanClass, new ConfigRegistry()).getProperties().get("name").getQualifiedType();
    }

    private void insertBatch(Iterable<Map.Entry<Integer, String>> entries) {
        PreparedBatch batch = handle.prepareBatch("insert into entry (id, name) values (:key, :value)");
        entries.forEach(entry -> batch.bindBean(entry).add());
        batch.execute();
    }

    private List<String> names() {
        return handle.createQuery("select name from entry order by id").mapTo(String.class).list();
    }

    public interface Named {
        CharSequence getName();
    }

    public interface Nicknamed extends Named {
        @Override
        @NVarchar
        String getName();
    }

    // Named comes first, to show that the order of declaration does not matter
    static class Opaque implements Named, Nicknamed {
        @Override
        public String getName() {
            return "opaque";
        }
    }

    /**
     * Hides the properties of {@link Opaque} from the {@link java.beans.Introspector}, as a native image does
     * for a class without reachability metadata.
     */
    public static class OpaqueBeanInfo extends SimpleBeanInfo {
        @Override
        public PropertyDescriptor[] getPropertyDescriptors() {
            return new PropertyDescriptor[0];
        }
    }

    public abstract static class Parent {
        public StringBuilder getName() {
            return new StringBuilder("parent");
        }
    }

    static class OpaqueChild extends Parent implements HasName {}

    public interface HasName {
        Object getName();
    }

    /**
     * Hides the properties of the superclass too.
     */
    public static class OpaqueChildBeanInfo extends OpaqueBeanInfo {}

    static class SetterOnly implements Named {
        @Override
        public String getName() {
            return "setter only";
        }

        public void setName(String name) {}
    }

    public static class SetterOnlyBeanInfo extends SimpleBeanInfo {
        @Override
        public PropertyDescriptor[] getPropertyDescriptors() {
            try {
                return new PropertyDescriptor[] {new PropertyDescriptor("name", SetterOnly.class, null, "setName")};
            } catch (IntrospectionException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    static class Rejected implements Named {
        @Override
        public String getName() {
            return "rejected";
        }
    }

    /**
     * Rejects the class, as a native image with exact reachability metadata does.
     */
    public static class RejectedBeanInfo extends SimpleBeanInfo {
        @Override
        public PropertyDescriptor[] getPropertyDescriptors() {
            throw new MissingReflectionRegistrationError("rejected");
        }
    }

    /**
     * Has the name of the GraalVM error, which is not on the class path.
     */
    static class MissingReflectionRegistrationError extends LinkageError {
        private static final long serialVersionUID = 1L;

        MissingReflectionRegistrationError(String message) {
            super(message);
        }
    }

    static class Broken implements Named {
        @Override
        public String getName() {
            return "broken";
        }
    }

    /**
     * Fails, as a class with a missing dependency does.
     */
    public static class BrokenBeanInfo extends SimpleBeanInfo {
        @Override
        public PropertyDescriptor[] getPropertyDescriptors() {
            throw new NoClassDefFoundError("broken");
        }
    }

    static class RejectedWithoutInterface {}

    public static class RejectedWithoutInterfaceBeanInfo extends RejectedBeanInfo {}
}
