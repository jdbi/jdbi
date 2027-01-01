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
package org.jdbi.v3.core.result.internal;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisabledInNativeImage // reflects over the JDBC interfaces
public class TestCallableStatementResultSet {

    /**
     * Every getter by index that both interfaces have, except the deprecated ones.
     */
    static Stream<Method> sharedGetters() {
        return Arrays.stream(ResultSet.class.getMethods())
            .filter(m -> m.getName().startsWith("get") && !m.isAnnotationPresent(Deprecated.class))
            .filter(m -> m.getParameterCount() > 0 && m.getParameterTypes()[0] == int.class)
            .filter(m -> Arrays.stream(CallableStatement.class.getMethods())
                .anyMatch(c -> c.getName().equals(m.getName()) && Arrays.equals(c.getParameterTypes(), m.getParameterTypes())));
    }

    @ParameterizedTest
    @MethodSource("sharedGetters")
    void forwardsToTheSameGetterOfTheStatement(Method getter) throws Exception {
        SQLException fromDriver = new SQLException("from driver");
        CallableStatement stmt = Mockito.mock(CallableStatement.class, invocation -> {
            assertThat(invocation.getMethod().getName()).isEqualTo(getter.getName());
            assertThat(invocation.getMethod().getParameterTypes()).isEqualTo(getter.getParameterTypes());
            assertThat(invocation.<Integer>getArgument(0)).isEqualTo(3);
            throw fromDriver;
        });
        Object[] args = new Object[getter.getParameterCount()];
        args[0] = 3;

        assertThatThrownBy(() -> getter.invoke(new CallableStatementResultSet(stmt, "label"), args))
            .isInstanceOf(InvocationTargetException.class)
            .hasCause(fromDriver);
    }

    @Test
    void namesTheParameterWhenItRejectsAnOperation() {
        ResultSet rs = new CallableStatementResultSet(Mockito.mock(CallableStatement.class), "Parameter 'result'");

        assertThatThrownBy(rs::next).isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("Parameter 'result'");
        assertThatThrownBy(() -> rs.getBinaryStream(1)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> rs.getString("result")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> rs.getMetaData().getColumnCount()).isInstanceOf(UnsupportedOperationException.class);
    }
}
