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
package org.jdbi.v3.sqlobject.statement.internal;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.generic.GenericTypes;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.core.qualifier.Qualifiers;
import org.jdbi.v3.core.statement.Call;
import org.jdbi.v3.core.statement.OutParameters;
import org.jdbi.v3.sqlobject.customizer.OutParameter;

import static java.lang.String.format;

public class SqlCallHandler extends CustomizingStatementHandler<Call> {
    private static final Consumer<OutParameters> IGNORE_OUT_PARAMETERS = outParameters -> {};

    private final Function<Call, ?> invoker;

    public SqlCallHandler(Class<?> sqlObjectType, Method method) {
        super(sqlObjectType, method);
        invoker = createInvoker(sqlObjectType, method);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Function<Call, ?> createInvoker(Class<?> sqlObjectType, Method method) {
        Type returnType = GenericTypes.resolveType(method.getGenericReturnType(), sqlObjectType);
        Class<?> returnClass = GenericTypes.getErasedType(returnType);
        for (int idx = 0; idx < method.getParameterCount(); idx++) {
            final int pIdx = idx;
            Parameter p = method.getParameters()[idx];
            if (p.getType().equals(Function.class)) {
                return call -> call.invoke((Function) call.getConfig(SqlObjectStatementConfiguration.class).getArgs()[pIdx]);
            } else if (p.getType().equals(Consumer.class)) {
                return call -> {
                    call.invoke((Consumer) call.getConfig(SqlObjectStatementConfiguration.class).getArgs()[pIdx]);
                    return null;
                };
            }
        }
        if (Void.TYPE.equals(returnClass)) {
            return call -> {
                call.invoke(IGNORE_OUT_PARAMETERS);
                return null;
            };
        } else if (OutParameters.class.isAssignableFrom(returnClass)) {
            return Call::invoke;
        }

        OutParameter[] outParameters = method.getAnnotationsByType(OutParameter.class);
        if (outParameters.length != 1) {
            throw new IllegalArgumentException(format(
                "@SqlCall method %s must return void or OutParameters, or have exactly one @OutParameter to return its value", method));
        }
        String name = outParameters[0].name();
        QualifiedType<?> type = QualifiedType.of(returnType).withAnnotations(new Qualifiers().findFor(method));
        Function<OutParameters, ?> readValue = createValueReader(name, type);
        return call -> call.invoke(readValue);
    }

    private static Function<OutParameters, ?> createValueReader(String name, QualifiedType<?> type) {
        // The qualifiers of the method apply to the value in the Optional, as for @SqlQuery.
        Optional<QualifiedType<?>> optionalValueType = type.flatMapType(t -> GenericTypes.findGenericParameter(t, Optional.class));
        if (optionalValueType.isPresent()) {
            QualifiedType<?> valueType = optionalValueType.get();
            return out -> Optional.ofNullable(out.getParameter(name, valueType));
        }
        return out -> out.getParameter(name, type);
    }

    @Override
    Call createStatement(Handle handle, String locatedSql) {
        return handle.createCall(locatedSql);
    }

    @Override
    void configureReturner(Call call, SqlObjectStatementConfiguration cfg) {
        cfg.setReturner(() -> invoker.apply(call));
    }
}
