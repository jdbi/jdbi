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

import java.io.Reader;
import java.math.BigDecimal;
import java.net.URL;
import java.sql.Array;
import java.sql.Blob;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Date;
import java.sql.NClob;
import java.sql.Ref;
import java.sql.ResultSetMetaData;
import java.sql.RowId;
import java.sql.SQLException;
import java.sql.SQLXML;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.Calendar;
import java.util.Map;

/**
 * Presents the output parameters of a {@link CallableStatement} as the columns of a row, so that a
 * {@link org.jdbi.v3.core.mapper.ColumnMapper} can read them. The column index is the parameter index.
 * <br>
 * This class converts no values. A conversion that the driver does not support for output parameters fails with the
 * exception of the driver.
 */
public final class CallableStatementResultSet extends UnsupportedResultSet {
    private final CallableStatement stmt;
    private final String label;

    /**
     * @param stmt  an executed statement
     * @param label describes the parameter that is read, for use in error messages
     */
    public CallableStatementResultSet(CallableStatement stmt, String label) {
        this.stmt = stmt;
        this.label = label;
    }

    @Override
    UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException(label + " is an output parameter. "
            + "A column mapper must read it by index, with a getter that CallableStatement also has.");
    }

    @Override
    public ResultSetMetaData getMetaData() {
        return new EmptyResultSetMetaData() {
            @Override
            public int getColumnCount() {
                throw unsupported();
            }

            @Override
            public String getColumnLabel(int column) {
                return label;
            }
        };
    }

    @Override
    public boolean wasNull() throws SQLException {
        return stmt.wasNull();
    }

    @Override
    public String getString(int columnIndex) throws SQLException {
        return stmt.getString(columnIndex);
    }

    @Override
    public boolean getBoolean(int columnIndex) throws SQLException {
        return stmt.getBoolean(columnIndex);
    }

    @Override
    public byte getByte(int columnIndex) throws SQLException {
        return stmt.getByte(columnIndex);
    }

    @Override
    public short getShort(int columnIndex) throws SQLException {
        return stmt.getShort(columnIndex);
    }

    @Override
    public int getInt(int columnIndex) throws SQLException {
        return stmt.getInt(columnIndex);
    }

    @Override
    public long getLong(int columnIndex) throws SQLException {
        return stmt.getLong(columnIndex);
    }

    @Override
    public float getFloat(int columnIndex) throws SQLException {
        return stmt.getFloat(columnIndex);
    }

    @Override
    public double getDouble(int columnIndex) throws SQLException {
        return stmt.getDouble(columnIndex);
    }

    @Override
    public byte[] getBytes(int columnIndex) throws SQLException {
        return stmt.getBytes(columnIndex);
    }

    @Override
    public Date getDate(int columnIndex) throws SQLException {
        return stmt.getDate(columnIndex);
    }

    @Override
    public Time getTime(int columnIndex) throws SQLException {
        return stmt.getTime(columnIndex);
    }

    @Override
    public Timestamp getTimestamp(int columnIndex) throws SQLException {
        return stmt.getTimestamp(columnIndex);
    }

    @Override
    public Object getObject(int columnIndex) throws SQLException {
        return stmt.getObject(columnIndex);
    }

    @Override
    public Reader getCharacterStream(int columnIndex) throws SQLException {
        return stmt.getCharacterStream(columnIndex);
    }

    @Override
    public BigDecimal getBigDecimal(int columnIndex) throws SQLException {
        return stmt.getBigDecimal(columnIndex);
    }

    @Override
    public Statement getStatement() throws SQLException {
        return stmt;
    }

    @Override
    public Object getObject(int columnIndex, Map<String, Class<?>> map) throws SQLException {
        return stmt.getObject(columnIndex, map);
    }

    @Override
    public Ref getRef(int columnIndex) throws SQLException {
        return stmt.getRef(columnIndex);
    }

    @Override
    public Blob getBlob(int columnIndex) throws SQLException {
        return stmt.getBlob(columnIndex);
    }

    @Override
    public Clob getClob(int columnIndex) throws SQLException {
        return stmt.getClob(columnIndex);
    }

    @Override
    public Array getArray(int columnIndex) throws SQLException {
        return stmt.getArray(columnIndex);
    }

    @Override
    public Date getDate(int columnIndex, Calendar cal) throws SQLException {
        return stmt.getDate(columnIndex, cal);
    }

    @Override
    public Time getTime(int columnIndex, Calendar cal) throws SQLException {
        return stmt.getTime(columnIndex, cal);
    }

    @Override
    public Timestamp getTimestamp(int columnIndex, Calendar cal) throws SQLException {
        return stmt.getTimestamp(columnIndex, cal);
    }

    @Override
    public URL getURL(int columnIndex) throws SQLException {
        return stmt.getURL(columnIndex);
    }

    @Override
    public RowId getRowId(int columnIndex) throws SQLException {
        return stmt.getRowId(columnIndex);
    }

    @Override
    public NClob getNClob(int columnIndex) throws SQLException {
        return stmt.getNClob(columnIndex);
    }

    @Override
    public SQLXML getSQLXML(int columnIndex) throws SQLException {
        return stmt.getSQLXML(columnIndex);
    }

    @Override
    public String getNString(int columnIndex) throws SQLException {
        return stmt.getNString(columnIndex);
    }

    @Override
    public Reader getNCharacterStream(int columnIndex) throws SQLException {
        return stmt.getNCharacterStream(columnIndex);
    }

    @Override
    public <T> T getObject(int columnIndex, Class<T> type) throws SQLException {
        return stmt.getObject(columnIndex, type);
    }
}
