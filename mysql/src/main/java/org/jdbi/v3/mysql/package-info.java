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
/**
 * MySQL-specific JDBC argument bindings for Java date and time types.
 *
 * <p>{@link org.jdbi.v3.mysql.MysqlPlugin} binds {@link java.time.OffsetDateTime}
 * and {@link java.time.ZonedDateTime} as JDBC {@code TIMESTAMP} values. It binds
 * {@link java.time.OffsetTime} as a JDBC {@code TIME} value after dropping the
 * offset. MySQL does not store the zone or offset of any of these types.</p>
 */
package org.jdbi.v3.mysql;
