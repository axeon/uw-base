package uw.dao.util;

import com.mysql.cj.jdbc.ConnectionImpl;
import com.mysql.cj.jdbc.JdbcConnection;
import com.mysql.cj.conf.PropertyKey;
import uw.dao.vo.FieldMetaInfo;
import uw.dao.vo.TableMetaInfo;

import java.lang.reflect.Field;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

/**
 * Dao反射工具类.
 *
 * @author zhangjin
 */
public class DaoReflectUtils {

    /**
     * 构造函数.
     */
    private DaoReflectUtils() {
    }

    /**
     * 在preparedStatement中动态set数值.
     *
     * @param pstmt    PreparedStatement
     * @param entity   Object 类的实例
     * @param fmi      列信息
     * @param sequence int 次序
     * @throws Exception 异常
     */
    public static Object DAOLiteSaveReflect(PreparedStatement pstmt, Object entity, FieldMetaInfo fmi, int sequence) throws IllegalAccessException, SQLException {
        Field fd = fmi.getField();
        Class<?> cls = fd.getType();
        Object value = fd.get(entity);
        // 包装类型为 null 时，setInt/setLong 等会因自动拆箱抛 NPE。
        // 统一用 setObject，JDBC 驱动会将 null 映射为对应列的 NULL；基本类型永不为 null，正常走对应 setter。
        if (value == null) {
            pstmt.setObject(sequence, null);
            return value;
        }
        // 按字段类型绑定，与结果集行映射（RowMapper.columnLoader）是同一组类型
        if (cls == int.class || cls == Integer.class) {
            pstmt.setInt(sequence, (Integer) value);
        } else if (cls == String.class) {
            pstmt.setString(sequence, (String) value);
        } else if (cls == Date.class) {
            pstmt.setTimestamp(sequence, DaoValueUtils.dateToTimestamp((Date) value));
        } else if (cls == long.class || cls == Long.class) {
            pstmt.setLong(sequence, (Long) value);
        } else if (cls == double.class || cls == Double.class) {
            pstmt.setDouble(sequence, (Double) value);
        } else if (cls == float.class || cls == Float.class) {
            pstmt.setFloat(sequence, (Float) value);
        } else if (cls == short.class || cls == Short.class) {
            pstmt.setShort(sequence, (Short) value);
        } else if (cls == byte.class || cls == Byte.class) {
            pstmt.setByte(sequence, (Byte) value);
        } else if (cls == boolean.class || cls == Boolean.class) {
            pstmt.setBoolean(sequence, (Boolean) value);
        } else {
            pstmt.setObject(sequence, value);
        }
        return value;
    }

    /**
     * 通用的反射更新方法.
     *
     * @param pstmt    PreparedStatement对象
     * @param sequence 序列
     * @param value    数值
     * @throws Exception 异常
     */
    public static void CommandUpdateReflect(PreparedStatement pstmt, int sequence, Object value) throws SQLException {
        if (value instanceof Date date) {
            pstmt.setTimestamp(sequence, DaoValueUtils.dateToTimestamp(date));
        } else {
            pstmt.setObject(sequence, value);
        }
    }

    /**
     * 结果集行到实体的映射：按列号取值，每个字段用哪种取值、写值方式在建映射时按字段类型选定一次，逐行不再判断类型。
     * 一个结果集建一次，逐行调用 {@link #mapRow}。
     */
    public static final class RowMapper {

        /**
         * 把结果集当前行的某一列写进实体的一个字段.
         */
        @FunctionalInterface
        private interface ColumnLoader {

            /**
             * 写一列.
             *
             * @param rs          结果集，已定位到要写的那一行
             * @param columnIndex 列号，从 1 开始
             * @param entity      实体
             * @throws SQLException           取值失败
             * @throws IllegalAccessException 写字段失败
             */
            void load(ResultSet rs, int columnIndex, Object entity) throws SQLException, IllegalAccessException;
        }

        /**
         * 要读的结果集列号，与 loaders 一一对应.
         */
        private final int[] columnIndexes;

        /**
         * 每个列号对应的装载器.
         */
        private final ColumnLoader[] loaders;

        /**
         * 构造函数.
         *
         * @param columnIndexes 列号
         * @param loaders       装载器
         */
        private RowMapper(int[] columnIndexes, ColumnLoader[] loaders) {
            this.columnIndexes = columnIndexes;
            this.loaders = loaders;
        }

        /**
         * 按结果集的列建立映射。只收实体里有的列；同名列只收第一个，与按列名取值时取第一个同名列的语义一致.
         *
         * @param emi 实体信息
         * @param rs  结果集
         * @return RowMapper
         * @throws SQLException 读取结果集元数据或连接属性失败
         */
        public static RowMapper of(TableMetaInfo emi, ResultSet rs) throws SQLException {
            ResultSetMetaData rsm = rs.getMetaData();
            int colsCount = rsm.getColumnCount();
            int[] columnIndexes = new int[colsCount];
            ColumnLoader[] loaders = new ColumnLoader[colsCount];
            Set<FieldMetaInfo> mapped = new HashSet<>(colsCount * 2);
            // 连接与时区只在遇到第一个时间字段时取一次，同一个结果集里各时间列共用
            JdbcConnection con = null;
            ZoneId dateZone = null;
            ZoneId timestampZone = null;
            boolean zoneResolved = false;
            int size = 0;
            for (int k = 1; k <= colsCount; k++) {
                FieldMetaInfo fmi = emi.getInfoByColumnName(rsm.getColumnLabel(k).toLowerCase());
                if (fmi == null || !mapped.add(fmi)) {
                    continue;
                }
                ColumnLoader loader;
                if (fmi.getField().getType() == Date.class) {
                    if (!zoneResolved) {
                        zoneResolved = true;
                        con = connection(rs);
                        if (con != null) {
                            dateZone = defaultZone(con);
                            timestampZone = connectionTimeZone(con);
                        }
                    }
                    // 只有 DATE、DATETIME（TIMESTAMP） 列能确定 getTimestamp 所用的时区，其余列类型传 null、仍用 getTimestamp
                    int sqlType = rsm.getColumnType(k);
                    loader = dateLoader(fmi.getField(), sqlType == Types.DATE ? dateZone : sqlType == Types.TIMESTAMP ? timestampZone : null);
                } else {
                    loader = columnLoader(fmi);
                }
                columnIndexes[size] = k;
                loaders[size] = loader;
                size++;
            }
            if (size == colsCount) {
                return new RowMapper(columnIndexes, loaders);
            }
            return new RowMapper(Arrays.copyOf(columnIndexes, size), Arrays.copyOf(loaders, size));
        }

        /**
         * 把结果集的当前行写进实体.
         *
         * @param rs     结果集，已定位到要写的那一行
         * @param entity 实体
         * @throws SQLException           取值失败
         * @throws IllegalAccessException 写字段失败
         */
        public void mapRow(ResultSet rs, Object entity) throws SQLException, IllegalAccessException {
            for (int i = 0; i < columnIndexes.length; i++) {
                loaders[i].load(rs, columnIndexes[i], entity);
            }
        }

        /**
         * 按字段类型选定取值与写入方式.
         *
         * @param fmi 列信息，字段类型是 Date 时不要用这个方法，走 dateLoader
         * @return ColumnLoader
         */
        private static ColumnLoader columnLoader(FieldMetaInfo fmi) {
            Field fd = fmi.getField();
            Class<?> cls = fd.getType();
            if (cls == int.class) {
                return (r, i, e) -> fd.setInt(e, r.getInt(i));
            }
            if (cls == Integer.class) {
                return (r, i, e) -> {
                    int v = r.getInt(i);
                    fd.set(e, r.wasNull() ? null : v);
                };
            }
            if (cls == long.class) {
                return (r, i, e) -> fd.setLong(e, r.getLong(i));
            }
            if (cls == Long.class) {
                return (r, i, e) -> {
                    long v = r.getLong(i);
                    fd.set(e, r.wasNull() ? null : v);
                };
            }
            if (cls == String.class) {
                return (r, i, e) -> fd.set(e, DaoValueUtils.nullToStr(r.getString(i)));
            }

            if (cls == double.class) {
                return (r, i, e) -> fd.setDouble(e, r.getDouble(i));
            }
            if (cls == Double.class) {
                return (r, i, e) -> {
                    double v = r.getDouble(i);
                    fd.set(e, r.wasNull() ? null : v);
                };
            }
            if (cls == float.class) {
                return (r, i, e) -> fd.setFloat(e, r.getFloat(i));
            }
            if (cls == Float.class) {
                return (r, i, e) -> {
                    float v = r.getFloat(i);
                    fd.set(e, r.wasNull() ? null : v);
                };
            }
            if (cls == short.class) {
                return (r, i, e) -> fd.setShort(e, r.getShort(i));
            }
            if (cls == Short.class) {
                return (r, i, e) -> {
                    short v = r.getShort(i);
                    fd.set(e, r.wasNull() ? null : v);
                };
            }
            if (cls == byte.class) {
                return (r, i, e) -> fd.setByte(e, r.getByte(i));
            }
            if (cls == Byte.class) {
                return (r, i, e) -> {
                    byte v = r.getByte(i);
                    fd.set(e, r.wasNull() ? null : v);
                };
            }
            if (cls == boolean.class) {
                return (r, i, e) -> fd.setBoolean(e, r.getBoolean(i));
            }
            if (cls == Boolean.class) {
                return (r, i, e) -> {
                    boolean v = r.getBoolean(i);
                    fd.set(e, r.wasNull() ? null : v);
                };
            }
            return (r, i, e) -> fd.set(e, r.getObject(i));
        }

        /**
         * 时间列的取值方式。能确定 getTimestamp 所用时区时，改取 LocalDateTime 再按该时区换算成 Date：
         * 线上传的是不带时区的日期文本，时间戳是驱动按某个时区算出来的，getTimestamp 每次都要新建 Calendar 来算，
         * 这一种取值快约 3 倍，得到的毫秒相同.
         *
         * @param fd   时间字段
         * @param zone 驱动的 getTimestamp 解释这一列所用的时区；为 null 表示确定不了，仍用 getTimestamp
         * @return ColumnLoader
         */
        private static ColumnLoader dateLoader(Field fd, ZoneId zone) {
            if (zone == null) {
                return (r, i, e) -> fd.set(e, r.getTimestamp(i));
            }
            return (r, i, e) -> {
                LocalDateTime ldt = r.getObject(i, LocalDateTime.class);
                // 夏令时结束那一小时同一个本地时间出现两次，驱动的日历取后一次
                fd.set(e, ldt == null ? null : Date.from(ldt.atZone(zone).withLaterOffsetAtOverlap().toInstant()));
            };
        }

        /**
         * 结果集所在的 MySQL 连接.
         *
         * @param rs 结果集
         * @return 连接；不是 MySQL 驱动的连接时返回 null
         */
        private static JdbcConnection connection(ResultSet rs) {
            try {
                return rs.getStatement().getConnection().unwrap(JdbcConnection.class);
            } catch (SQLException e) {
                return null;
            }
        }

        /**
         * 驱动解释 DATE 列所用的 JVM 默认时区：取驱动会话里那一份（驱动按 cacheDefaultTimeZone 属性缓存建连时的值），与 getTimestamp 用的是同一个对象.
         * TIME 列、存时间文本的字符串列驱动也按它解释，不走取 LocalDateTime 的那条路.
         *
         * @param con 连接
         * @return 时区；取不到时返回 null
         */
        private static ZoneId defaultZone(JdbcConnection con) {
            if (!(con instanceof ConnectionImpl impl)) {
                return null;
            }
            return impl.getSession().getServerSession().getDefaultTimeZone().toZoneId();
        }

        /**
         * 驱动的 getTimestamp 解释 DATETIME、TIMESTAMP 列所用的时区，与驱动 SqlTimestampValueFactory 的规则一致：
         * preserveInstants 为 false 时是 JVM 默认时区；否则是连接时区（connectionTimeZone），它没配置或是 LOCAL 时同样是 JVM 默认时区.
         *
         * @param con 连接
         * @return 时区；连接时区要等首次取值时才从服务器探测（connectionTimeZone=SERVER）时返回 null
         */
        private static ZoneId connectionTimeZone(JdbcConnection con) {
            if (con.getPropertySet().getBooleanProperty(PropertyKey.preserveInstants).getValue()) {
                String zone = con.getPropertySet().getStringProperty(PropertyKey.connectionTimeZone).getValue();
                if ("SERVER".equals(zone)) {
                    return null;
                }
                if (zone != null && !zone.isBlank() && !"LOCAL".equals(zone)) {
                    return ZoneId.of(zone);
                }
            }
            return defaultZone(con);
        }

    }

}
