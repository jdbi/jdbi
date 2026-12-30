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
package org.jdbi.v3.core.internal.lexer;

import java.lang.reflect.Field;
import java.util.stream.Stream;

import org.jdbi.v3.core.internal.IsolatingClassLoader;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

public class TestJdbiLexer {

    @ParameterizedTest
    @ValueSource(strings = {"ColonStatementLexer", "DefineStatementLexer", "HashStatementLexer", "SqlScriptLexer"})
    @DisabledInNativeImage // IsolatingClassLoader
    public void lexerInitializationFillsIntervalCache(String lexerName) throws Exception {
        // Isolate ANTLR too, so that no other test or lexer has filled the cache.
        Class<?> lexer = Class.forName("org.jdbi.v3.core.internal.lexer." + lexerName, true, new IsolatingClassLoader("org"));

        Field cache = intervalClass(lexer).getDeclaredField("cache");
        cache.setAccessible(true);

        assertThat((Object[]) cache.get(null)).isNotEmpty().doesNotContainNull();
    }

    // The build relocates ANTLR into the published jar, so find Interval through a signature and not by name.
    private static Class<?> intervalClass(Class<?> lexer) {
        Class<?> charStream = lexer.getConstructors()[0].getParameterTypes()[0];
        return Stream.of(charStream.getMethods())
            .filter(method -> "getText".equals(method.getName()))
            .findFirst()
            .orElseThrow()
            .getParameterTypes()[0];
    }
}
