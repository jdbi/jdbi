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
package org.jdbi.v3.json.internal;

import java.util.Optional;
import java.util.function.Function;

import org.jdbi.v3.core.argument.Argument;
import org.jdbi.v3.core.argument.Arguments;
import org.jdbi.v3.core.argument.QualifiedArgumentFactory;
import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.internal.JdbiOptionals;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.core.statement.UnableToCreateStatementException;
import org.jdbi.v3.json.EncodedJson;
import org.jdbi.v3.json.Json;
import org.jdbi.v3.json.JsonConfig;
import org.jdbi.v3.json.JsonMapper.TypedJsonMapper;

/**
 * converts a value object to json text and delegates to another factory to perform the
 * {@code @EncodedJson String} binding.
 * Matches any type qualified with {@code @Json}, including types with additional qualifiers.
 */
public class JsonArgumentFactory implements QualifiedArgumentFactory.Preparable {
    public static final QualifiedType<String> ENCODED_JSON = QualifiedType.of(String.class).with(EncodedJson.class);

    private static final String JSON_NOT_STORABLE = String.format(
        "No argument factory found for `@%s String` or 'String'",
        EncodedJson.class.getSimpleName()
    );

    @Override
    public Optional<Argument> build(QualifiedType<?> type, Object value, ConfigRegistry config) {
        if (!type.hasQualifier(Json.class)) {
            return Optional.empty();
        }
        return Optional.of(binderFor(type, config).apply(value));
    }

    // Prepares only plain @Json. A type with more qualifiers goes through build for each value, so that a factory
    // that the user registers later for that exact type takes precedence, also when it is not Preparable.
    @Override
    public Optional<Function<Object, Argument>> prepare(QualifiedType<?> type, ConfigRegistry config) {
        if (!type.hasQualifier(Json.class) || !type.equals(type.with(Json.class))) {
            return Optional.empty();
        }
        return Optional.of(binderFor(type, config));
    }

    private Function<Object, Argument> binderFor(QualifiedType<?> type, ConfigRegistry config) {
        TypedJsonMapper mapper = config.get(JsonConfig.class).getJsonMapper().forType(type, config);
        Arguments a = config.get(Arguments.class);
        // look for specialized json support first, revert to simple String binding if absent
        // prepareFor is empty when prepared arguments are disabled, so look up each value in that case
        Function<Object, Argument> bindJson = JdbiOptionals.findFirstPresent(
                () -> a.prepareFor(ENCODED_JSON),
                () -> a.prepareFor(String.class))
            .orElse(json -> findArgument(a, json));
        return value -> {
            String nullableJson = value == null ? null : mapper.toJson(value, config);
            String json = "null".equals(nullableJson) ? null : nullableJson; // json null -> sql null
            return bindJson.apply(json);
        };
    }

    private static Argument findArgument(Arguments a, Object json) {
        return JdbiOptionals.findFirstPresent(
                () -> a.findFor(ENCODED_JSON, json),
                () -> a.findFor(String.class, json))
            .orElseThrow(() -> new UnableToCreateStatementException(JSON_NOT_STORABLE));
    }
}
