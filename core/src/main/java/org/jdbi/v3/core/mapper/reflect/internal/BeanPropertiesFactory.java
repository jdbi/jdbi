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
package org.jdbi.v3.core.mapper.reflect.internal;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.annotation.Annotation;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.leangen.geantyref.GenericTypeReflector;
import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.config.internal.ConfigCache;
import org.jdbi.v3.core.config.internal.ConfigCaches;
import org.jdbi.v3.core.generic.GenericTypes;
import org.jdbi.v3.core.internal.JdbiClassUtils;
import org.jdbi.v3.core.internal.JdbiClassUtils.MethodHandleHolder;
import org.jdbi.v3.core.internal.exceptions.Unchecked;
import org.jdbi.v3.core.mapper.reflect.internal.BeanPropertiesFactory.BeanPojoProperties.BeanPojoProperty;
import org.jdbi.v3.core.mapper.reflect.internal.BeanPropertiesFactory.BeanPojoProperties.PropertiesHolder;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.core.qualifier.Qualifiers;
import org.jdbi.v3.core.statement.UnableToCreateStatementException;

public class BeanPropertiesFactory {

    private static final ConfigCache<Type, PropertiesHolder<?>> PROPERTY_CACHE =
            ConfigCaches.declare((config, type) -> new PropertiesHolder<>(config, type));

    private static final ConfigCache<Class<?>, Map<String, BeanPojoProperty<?>>> ARGUMENT_PROPERTY_CACHE =
            ConfigCaches.declare(BeanPropertiesFactory::findArgumentProperties);

    private BeanPropertiesFactory() {}

    public static PojoProperties<?> propertiesFor(Type t, ConfigRegistry config) {
        return new BeanPojoProperties<>(t, config);
    }

    /**
     * Returns the properties to bind from an instance of the given class. A property that the class itself does not
     * provide comes from its public superclasses and interfaces. A native image needs this for a class without
     * reachability metadata that implements an interface with metadata.
     *
     * @param <T> the bean type
     * @param beanClass the runtime class of the bean
     * @param config the configuration
     * @return the properties, which can not create an instance
     */
    public static <T> PojoProperties<T> argumentPropertiesFor(Class<T> beanClass, ConfigRegistry config) {
        return new BeanArgumentProperties<>(beanClass, config);
    }

    private static Map<String, BeanPojoProperty<?>> findArgumentProperties(ConfigRegistry config, Class<?> beanClass) {
        final Type beanType = addMissingWildcards(beanClass);
        final Map<String, BeanPojoProperty<?>> properties = new HashMap<>();
        LinkageError failure = null;
        for (Class<?> type : withAccessibleSupertypes(beanClass)) {
            try {
                propertyDescriptors(type)
                        .filter(p -> isMissing(properties.get(p.getName()), p))
                        .forEach(p -> properties.put(p.getName(), new BeanPojoProperty<>(config, p, beanType)));
            } catch (LinkageError e) {
                if (!isMissingRegistration(e)) {
                    throw e;
                }
                if (failure == null) {
                    failure = e;
                }
            }
        }
        if (properties.isEmpty() && failure != null) {
            throw failure;
        }
        return properties;
    }

    /**
     * A native image with exact reachability metadata rejects a type that is not registered. The error class exists only
     * in GraalVM, so this compares its name.
     */
    private static boolean isMissingRegistration(LinkageError e) {
        return e.getClass().getName().endsWith("MissingReflectionRegistrationError");
    }

    private static boolean isMissing(BeanPojoProperty<?> known, PropertyDescriptor candidate) {
        return known == null || (known.getter == null && candidate.getReadMethod() != null);
    }

    /**
     * The type itself comes first, then superclasses, then interfaces. An interface comes before the interfaces it extends.
     */
    private static List<Class<?>> withAccessibleSupertypes(Class<?> type) {
        final List<Class<?>> superclasses = new ArrayList<>();
        final List<Class<?>> interfaces = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            if (c != type) {
                superclasses.add(c);
            }
            addInterfaces(c, interfaces);
        }
        final Stream<Class<?>> supertypes = Stream.concat(superclasses.stream(), interfaces.stream())
                .filter(BeanPropertiesFactory::isAccessible);
        return Stream.concat(Stream.of(type), supertypes).toList();
    }

    private static void addInterfaces(Class<?> type, List<Class<?>> interfaces) {
        for (Class<?> candidate : type.getInterfaces()) {
            if (!interfaces.contains(candidate)) {
                int index = 0;
                while (index < interfaces.size() && !interfaces.get(index).isAssignableFrom(candidate)) {
                    index++;
                }
                interfaces.add(index, candidate);
                addInterfaces(candidate, interfaces);
            }
        }
    }

    private static boolean isAccessible(Class<?> type) {
        return Modifier.isPublic(type.getModifiers())
                && type.getModule().isExported(type.getPackageName(), BeanPropertiesFactory.class.getModule());
    }

    private static Stream<PropertyDescriptor> propertyDescriptors(Class<?> type) {
        try {
            return Arrays.stream(Introspector.getBeanInfo(type).getPropertyDescriptors())
                    .filter(BeanPropertiesFactory::shouldSeeProperty);
        } catch (IntrospectionException e) {
            throw new IllegalArgumentException("Failed to inspect bean " + type, e);
        }
    }

    private static Type addMissingWildcards(Type type) {
        if (GenericTypeReflector.isMissingTypeParameters(type)) {
            return GenericTypeReflector.addWildcardParameters(
                    GenericTypeReflector.erase(type));
        }
        return type;
    }

    private static boolean shouldSeeProperty(PropertyDescriptor pd) {
        final Method read = pd.getReadMethod();
        if (read == null) {
            return pd.getWriteMethod() != null;
        }
        // 'class' isn't really a property
        return read.getParameterCount() == 0
                && read.getDeclaringClass() != Object.class;
    }

    static class BeanArgumentProperties<T> extends PojoProperties<T> {

        private final Class<T> beanClass;
        private final ConfigRegistry config;

        BeanArgumentProperties(Class<T> beanClass, ConfigRegistry config) {
            super(beanClass);
            this.beanClass = beanClass;
            this.config = config;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        @Override
        public Map<String, BeanPojoProperty<T>> getProperties() {
            return (Map) ARGUMENT_PROPERTY_CACHE.get(beanClass, config);
        }

        @Override
        public PojoBuilder<T> create() {
            throw new UnsupportedOperationException("Argument properties can not create an instance of " + beanClass);
        }
    }

    static class BeanPojoProperties<T> extends PojoProperties<T> {

        private final ConfigRegistry config;

        BeanPojoProperties(Type type, ConfigRegistry config) {
            super(type);
            this.config = config;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        @Override
        public Map<String, BeanPojoProperty<T>> getProperties() {
            return (Map) PROPERTY_CACHE.get(getType(), config).properties;
        }

        @Override
        public PojoBuilder<T> create() {
            @SuppressWarnings("unchecked")
            final PropertiesHolder<T> holder = (PropertiesHolder<T>) PROPERTY_CACHE.get(getType(), config);
            final T instance = holder.getInstance();
            return new PojoBuilder<>() {
                @Override
                public void set(String property, Object value) {
                    holder.properties.get(property)
                            .setter()
                            .accept(instance, value);
                }

                @Override
                public T build() {
                    return instance;
                }
            };
        }

        static class BeanPojoProperty<T> implements PojoProperty<T> {

            final PropertyDescriptor descriptor;
            final QualifiedType<?> qualifiedType;
            final ConcurrentMap<Class<?>, Optional<Annotation>> annoCache = new ConcurrentHashMap<>();
            final Function<Object, Object> getter;
            final BiConsumer<Object, Object> setter;
            final Type actualBeanType;

            BeanPojoProperty(ConfigRegistry config, PropertyDescriptor property, Type actualBeanType) {
                this.descriptor = property;
                this.actualBeanType = actualBeanType;
                this.qualifiedType = determineQualifiedType();
                getter = Optional.ofNullable(descriptor.getReadMethod())
                        .map(method -> JdbiClassUtils.unreflect(config, method))
                        .map(mh -> mh.asType(MethodType.methodType(Object.class, Object.class)))
                        .map(mh -> Unchecked.function(mh::invokeExact))
                        .orElse(null);
                setter = Optional.ofNullable(descriptor.getWriteMethod())
                        .map(method -> JdbiClassUtils.unreflect(config, method))
                        .map(mh -> mh.asType(MethodType.methodType(void.class, Object.class, Object.class)))
                        .map(mh -> Unchecked.biConsumer(mh::invokeExact))
                        .orElse(null);
            }

            protected Function<Object, Object> getter() {
                if (getter == null) {
                    throw new UnableToCreateStatementException(String.format(
                            "No getter method found for bean property [%s] on [%s]",
                            getName(), qualifiedType));
                }
                return getter;
            }

            protected BiConsumer<Object, Object> setter() {
                if (setter == null) {
                    throw new UnableToCreateStatementException(String.format(
                            "No setter method found for bean property [%s] on [%s]",
                            getName(), qualifiedType));
                }
                return setter;
            }

            @Override
            public String getName() {
                return descriptor.getName();
            }

            @Override
            public QualifiedType<?> getQualifiedType() {
                return qualifiedType;
            }

            private QualifiedType<?> determineQualifiedType() {
                Parameter setterParam = Optional.ofNullable(descriptor.getWriteMethod())
                        .map(m -> m.getParameterCount() > 0 ? m.getParameters()[0] : null)
                        .orElse(null);

                return QualifiedType.of(
                                GenericTypeReflector.reduceBounded(GenericTypeReflector.annotate(
                                                GenericTypeReflector.resolveExactType(
                                                        Optional.ofNullable(descriptor.getReadMethod())
                                                                .map(m -> GenericTypeReflector.getExactReturnType(m, actualBeanType))
                                                                .orElseGet(() -> GenericTypeReflector.getExactParameterTypes(descriptor.getWriteMethod(), actualBeanType)[0]),
                                                        actualBeanType)))
                                        .getType())
                        .withAnnotations(
                                new Qualifiers().findFor(descriptor.getReadMethod(), descriptor.getWriteMethod(), setterParam));
            }

            @Override
            public <A extends Annotation> Optional<A> getAnnotation(Class<A> anno) {
                return annoCache.computeIfAbsent(anno, x ->
                                Stream.of(descriptor.getWriteMethod(), descriptor.getReadMethod())
                                        .filter(Objects::nonNull)
                                        .map(m -> m.getAnnotation(anno))
                                        .filter(Objects::nonNull)
                                        .findFirst()
                                        .map(Annotation.class::cast))
                        .map(anno::cast);
            }

            @Override
            public Object get(T pojo) {
                return getter().apply(pojo);
            }
        }

        static class PropertiesHolder<T> {

            final Class<?> clazz;
            final Map<String, BeanPojoProperty<?>> properties;
            final MethodHandleHolder<?> ctorHandleHolder;

            PropertiesHolder(ConfigRegistry config, Type type) {
                this.clazz = GenericTypes.getErasedType(type);
                properties = propertyDescriptors(clazz)
                        .map(p -> new BeanPojoProperty<>(config, p, addMissingWildcards(type)))
                        .collect(Collectors.toMap(PojoProperty::getName, Function.identity()));

                ctorHandleHolder = JdbiClassUtils.findConstructor(config, this.clazz);
            }

            @SuppressWarnings({ "unchecked", "PMD.LambdaCanBeMethodReference" })
            public T getInstance() {
                return (T) ctorHandleHolder.invoke(handle -> handle.invokeExact());
            }
        }
    }
}
