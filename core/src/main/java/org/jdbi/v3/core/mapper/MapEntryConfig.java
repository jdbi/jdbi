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
package org.jdbi.v3.core.mapper;

/**
 * Configures the columns that map entry keys and values are loaded from. The implementing class describes how keys and
 * values are loaded if a column is unset.
 *
 * @param <This> the type of the config object
 */
public interface MapEntryConfig<This> {

    String getKeyColumn();

    /**
     * Sets the column that map entry keys are loaded from. If set, keys will be loaded from the given column, using the {@link ColumnMapper} registered
     * for the key type.
     *
     * @param keyColumn the key column name. not null
     * @return this config object, for call chaining
     */
    This setKeyColumn(String keyColumn);

    String getValueColumn();

    /**
     * Sets the column that map entry values are loaded from. If set, values will be loaded from the given column, using the {@link ColumnMapper}
     * registered for the value type.
     *
     * @param valueColumn the value column name. not null
     * @return this config object, for call chaining
     */
    This setValueColumn(String valueColumn);

}
