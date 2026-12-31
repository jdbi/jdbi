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

import org.jdbi.v3.core.config.JdbiConfig;

/**
 * Configuration class for MapEntryMapper.
 * <p>
 * If only one column is set, the other element is loaded using the {@link RowMapper} registered for its type, from
 * whichever columns that row mapper uses.
 * <p>
 * If neither column is set, and the key or value type has no {@link RowMapper}, a key type that has a {@link ColumnMapper}
 * is loaded from the first column. If the key comes from the first column, a value type that has a {@link ColumnMapper} is
 * loaded from the second column.
 * In all other cases, an element without a column is loaded using the {@link RowMapper} registered for its type.
 */
public class MapEntryMappers implements JdbiConfig<MapEntryMappers>, MapEntryConfig<MapEntryMappers> {
    public MapEntryMappers() {}

    private MapEntryMappers(MapEntryMappers that) {
        this.keyColumn = that.keyColumn;
        this.valueColumn = that.valueColumn;
    }

    private String keyColumn;
    private String valueColumn;

    @Override
    public String getKeyColumn() {
        return keyColumn;
    }

    /**
     * Sets the column that map entry keys are loaded from. If set, keys will be loaded from the given column, using the {@link ColumnMapper} registered
     * for the key type. {@link MapEntryMappers} describes how keys are loaded if this is unset.
     *
     * @param keyColumn the key column name.
     * @return this config object, for call chaining
     */
    @Override
    public MapEntryMappers setKeyColumn(String keyColumn) {
        this.keyColumn = keyColumn;
        return this;
    }

    @Override
    public String getValueColumn() {
        return valueColumn;
    }

    /**
     * Sets the column that map entry values are loaded from. If set, values will be loaded from the given column, using the {@link ColumnMapper}
     * registered for the value type. {@link MapEntryMappers} describes how values are loaded if this is unset.
     *
     * @param valueColumn the value column name.
     * @return this config object, for call chaining
     */
    @Override
    public MapEntryMappers setValueColumn(String valueColumn) {
        this.valueColumn = valueColumn;
        return this;
    }

    @Override
    public MapEntryMappers createCopy() {
        return new MapEntryMappers(this);
    }
}
