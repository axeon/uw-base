package uw.dao.util;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uw.dao.annotation.ColumnMeta;
import uw.dao.annotation.TableMeta;
import uw.dao.vo.FieldMetaInfo;
import uw.dao.vo.TableMetaInfo;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RowMapper 对照旧实现（按列名取值、逐值判断类型）：各字段类型、空值、同名列、不同连接时区配置下，映射出的实体必须逐字段相同。
 * 只跑 SELECT 字面量，不碰任何表。
 */
@EnabledIfEnvironmentVariable(named = "UW_TEST_MYSQL_PASSWORD", matches = ".+")
class RowMapperTest {

    static final String URL = "jdbc:mysql://10.0.0.10:3308/uw_auth";

    static final String ALL_TYPES_SQL = "select 7 as id, -3 as i_int, cast(null as signed) as i_integer, 9007199254740993 as l_int,"
            + " 42 as l_integer, 'hi' as str, cast('2026-12-22 10:20:30.123' as datetime) as create_time,"
            + " cast('2026-12-22' as date) as date_time,"
            + " cast(null as datetime) as null_time, 1.5 as d_double, cast(null as double) as d_box, 2.5 as f_float,"
            + " cast(null as double) as f_box, 12 as s_short, cast(null as signed) as s_box, 3 as b_byte, cast(null as signed) as b_box,"
            + " 1 as b_bool, cast(null as signed) as bool_box, 'raw' as obj, 99 as not_mapped";

    static TableMetaInfo emi;

    @BeforeAll
    static void beforeAll() {
        emi = EntityMetaUtils.loadEntityMetaInfo(AllTypes.class);
    }

    static final TimeZone DEFAULT_ZONE = TimeZone.getDefault();

    @AfterAll
    static void afterAll() {
        TimeZone.setDefault(DEFAULT_ZONE);
    }

    @Test
    void allTypes_sameAsOldImplementation() throws Exception {
        AllTypes entity = mapWith(URL, ALL_TYPES_SQL);
        AllTypes base = mapOld(URL, ALL_TYPES_SQL);
        assertSameFields(entity, base);
        assertThat(entity.getId()).isEqualTo(7L);
        assertThat(entity.getLInt()).isEqualTo(9007199254740993L);
        assertThat(entity.getStr()).isEqualTo("hi");
        assertThat(entity.getCreateTime().getTime()).isEqualTo(base.getCreateTime().getTime());
        assertThat(entity.getObj()).isEqualTo("raw");
        assertThat(entity.getCreateTime().getClass()).isEqualTo(Date.class);
        assertThat(entity.getNotMappedField()).isNull();
    }

    @Test
    void nulls_sameAsOldImplementation() throws Exception {
        String sql = "select null as id, null as str, cast(null as datetime) as create_time, null as i_integer,"
                + " cast(null as double) as d_box, null as l_integer";
        assertSameFields(mapWith(URL, sql), mapOld(URL, sql));
    }

    @Test
    void duplicateColumnLabel_firstOneWins_sameAsOldImplementation() throws Exception {
        String sql = "select 1 as id, 2 as id, 3 as str, 4 as str";
        AllTypes entity = mapWith(URL, sql);
        assertSameFields(entity, mapOld(URL, sql));
        assertThat(entity.getId()).isEqualTo(1L);
    }

    @Test
    void manyRows_eachRowMappedIndependently() throws Exception {
        String sql = "with recursive n as (select 0 as x union all select x + 1 from n where x < 999)"
                + " select x as id, concat('s', x) as str, date_add('2026-01-01 00:00:00', interval x second) as create_time from n";
        try (Connection con = open(URL); Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            DaoReflectUtils.RowMapper mapper = DaoReflectUtils.RowMapper.of(emi, rs);
            List<AllTypes> list = new ArrayList<>();
            List<Object[]> expected = new ArrayList<>();
            while (rs.next()) {
                AllTypes e = new AllTypes();
                mapper.mapRow(rs, e);
                list.add(e);
                expected.add(new Object[]{rs.getLong(1), rs.getString(2), rs.getTimestamp(3)});
            }
            assertThat(list).hasSize(1000);
            for (int k = 0; k < list.size(); k++) {
                assertThat(list.get(k).getId()).isEqualTo(expected.get(k)[0]);
                assertThat(list.get(k).getStr()).isEqualTo(expected.get(k)[1]);
                assertThat(list.get(k).getCreateTime().getTime()).isEqualTo(((Date) expected.get(k)[2]).getTime());
            }
        }
    }

    /**
     * 连接时区配置变化时，时间字段仍与 getTimestamp 一致.
     *
     * @param params 连接参数
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "?connectionTimeZone=UTC", "?connectionTimeZone=America/New_York", "?connectionTimeZone=Asia/Tokyo&forceConnectionTimeZoneToSession=true",
            "?preserveInstants=false&connectionTimeZone=UTC", "?connectionTimeZone=LOCAL", "?connectionTimeZone=SERVER", "?useServerPrepStmts=true"})
    void timeField_sameAsGetTimestamp_underEveryTimeZoneConfig(String params) throws Exception {
        String sql = "select 1 as id, cast('2026-12-22 10:20:30.123' as datetime) as create_time,"
                + " cast('2026-12-22' as date) as date_time,"
                + " cast('1990-09-16 01:14:30.909' as datetime) as l_integer_key, cast(null as datetime) as null_time";
        for (String zone : new String[]{"Asia/Shanghai", "UTC", "America/New_York"}) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            try (Connection con = open(URL + params); Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                assertThat(rs.next()).as(zone + params).isTrue();
                AllTypes e = new AllTypes();
                DaoReflectUtils.RowMapper.of(emi, rs).mapRow(rs, e);
                assertThat(e.getCreateTime().getTime()).as(zone + params).isEqualTo(rs.getTimestamp("create_time").getTime());
                assertThat(e.getDateTime().getTime()).as(zone + params).isEqualTo(rs.getTimestamp("date_time").getTime());
                assertThat(e.getLIntegerKey().getTime()).as(zone + params).isEqualTo(rs.getTimestamp("l_integer_key").getTime());
                assertThat(e.getNullTime()).as(zone + params).isNull();
            } finally {
                TimeZone.setDefault(DEFAULT_ZONE);
            }
        }
    }

    /** 本地时区里不存在的时间（夏令时开始时跳过的那一小时）：驱动读不出来，这里按 java.time 的规则顺延，不抛异常. */
    @Test
    void timeInTheDaylightSavingGap_shiftsForwardInsteadOfThrowing() throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        try {
            AllTypes e = mapWith(URL, "select 1 as id, cast('2026-03-08 02:30:00' as datetime) as create_time");
            assertThat(e.getCreateTime().getTime()).isEqualTo(Timestamp.valueOf("2026-03-08 03:30:00").getTime());
        } finally {
            TimeZone.setDefault(DEFAULT_ZONE);
        }
    }

    @Test
    void throughHikariProxyConnection_timeFieldMatchesTimestamp() throws Exception {
        String sql = "select 1 as id, cast('2026-12-22 10:20:30.123' as datetime) as create_time, 'x' as str";
        try (HikariDataSource ds = new HikariDataSource()) {
            ds.setJdbcUrl(URL);
            ds.setUsername("uw");
            ds.setPassword(System.getenv("UW_TEST_MYSQL_PASSWORD"));
            ds.setMaximumPoolSize(1);
            try (Connection con = ds.getConnection(); Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                rs.next();
                AllTypes e = new AllTypes();
                DaoReflectUtils.RowMapper.of(emi, rs).mapRow(rs, e);
                assertThat(e.getCreateTime().getClass()).isEqualTo(Date.class);
                assertThat(e.getCreateTime().getTime()).isEqualTo(rs.getTimestamp("create_time").getTime());
            }
        }
    }

    /**
     * 不是 DATE、DATETIME 的列类型（TIME、YEAR、存时间文本的字符串列）：驱动对它们固定按 JVM 默认时区解释，这里仍用 getTimestamp，
     * 连接时区配成别的时区时读出的值也要与 getTimestamp 相同.
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "?connectionTimeZone=UTC", "?connectionTimeZone=America/New_York", "?useServerPrepStmts=true"})
    void timeFieldFromOtherColumnTypes_stillUsesGetTimestamp(String params) throws Exception {
        String sql = "select 1 as id, cast('12:00:00' as time) as create_time, cast('2026' as year) as date_time,"
                + " cast('12:00:00' as char) as null_time, cast('2026-01-02' as char) as l_integer_key";
        for (String zone : new String[]{"Asia/Shanghai", "UTC"}) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            try {
                AllTypes e = mapWith(URL + params, sql);
                AllTypes base = mapOld(URL + params, sql);
                assertThat(e.getCreateTime().getTime()).as(zone + params).isEqualTo(base.getCreateTime().getTime());
                assertThat(e.getDateTime().getTime()).as(zone + params).isEqualTo(base.getDateTime().getTime());
                assertThat(e.getNullTime().getTime()).as(zone + params).isEqualTo(base.getNullTime().getTime());
                assertThat(e.getLIntegerKey().getTime()).as(zone + params).isEqualTo(base.getLIntegerKey().getTime());
            } finally {
                TimeZone.setDefault(DEFAULT_ZONE);
            }
        }
    }

    /**
     * 连接建好之后再改 JVM 默认时区：驱动按建连时缓存的时区解释，这里取的是同一份缓存，读出的值仍相同.
     */
    @Test
    void defaultTimeZoneChangedAfterConnect_timeFieldMatchesTimestamp() throws Exception {
        String sql = "select 1 as id, cast('2026-12-22 10:20:30.123' as datetime) as create_time, cast('2026-12-22' as date) as date_time";
        try (Connection con = open(URL)) {
            TimeZone.setDefault(TimeZone.getTimeZone(DEFAULT_ZONE.equals(TimeZone.getTimeZone("UTC")) ? "Asia/Tokyo" : "UTC"));
            try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                rs.next();
                AllTypes e = new AllTypes();
                DaoReflectUtils.RowMapper.of(emi, rs).mapRow(rs, e);
                assertThat(e.getCreateTime().getTime()).isEqualTo(rs.getTimestamp("create_time").getTime());
                assertThat(e.getDateTime().getTime()).isEqualTo(rs.getTimestamp("date_time").getTime());
            } finally {
                TimeZone.setDefault(DEFAULT_ZONE);
            }
        }
    }

    /**
     * 写路径的参数绑定对照改造前（按类型的简单类名做字符串 switch）：每个字段类型、空值，绑定的参数读回来必须相同.
     * 只跑 SELECT，不碰任何表.
     */
    @Test
    void bindParameters_sameAsOldImplementation() throws Exception {
        AllTypes entity = new AllTypes();
        List<FieldMetaInfo> fmis = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        for (Field f : AllTypes.class.getDeclaredFields()) {
            if (f.isAnnotationPresent(ColumnMeta.class)) {
                FieldMetaInfo fmi = emi.getInfoByColumnName(f.getAnnotation(ColumnMeta.class).columnName());
                f.setAccessible(true);
                Object v = switch (f.getType().getSimpleName()) {
                    case "long" -> f.getName().equals("id") ? Long.valueOf(7L) : Long.valueOf(9007199254740993L);
                    case "int" -> Integer.valueOf(-3);
                    case "Integer" -> null;
                    case "Long" -> null;
                    case "String" -> "hi";
                    case "Date" -> new Date(1797901234123L);
                    case "double" -> 1.5d;
                    case "Double" -> null;
                    case "float" -> 2.5f;
                    case "Float" -> null;
                    case "short" -> (short) 12;
                    case "Short" -> null;
                    case "byte" -> (byte) 3;
                    case "Byte" -> null;
                    case "boolean" -> true;
                    case "Boolean" -> null;
                    default -> "raw";
                };
                f.set(entity, v);
                fmis.add(fmi);
                values.add(v);
            }
        }
        String sql = "select " + String.join(", ", Collections.nCopies(fmis.size(), "?"));
        try (Connection con = open(URL)) {
            Object[] actual = bindAndRead(con, sql, entity, fmis, true);
            Object[] expected = bindAndRead(con, sql, entity, fmis, false);
            assertThat(actual).containsExactly(expected);
            // 基线里确实是既有空值又有非空值，不是两边都空
            assertThat(expected).containsNull();
            assertThat(expected).contains(Timestamp.valueOf("2026-12-22 09:00:34.123").toString(), "hi", 9007199254740993L);
        }
    }

    static Object[] bindAndRead(Connection con, String sql, AllTypes entity, List<FieldMetaInfo> fmis, boolean newImpl) throws Exception {
        try (PreparedStatement pstmt = con.prepareStatement(sql)) {
            for (int k = 0; k < fmis.size(); k++) {
                if (newImpl) {
                    DaoReflectUtils.DAOLiteSaveReflect(pstmt, entity, fmis.get(k), k + 1);
                } else {
                    bindOld(pstmt, entity, fmis.get(k), k + 1);
                }
            }
            try (ResultSet rs = pstmt.executeQuery()) {
                assertThat(rs.next()).isTrue();
                Object[] row = new Object[fmis.size()];
                for (int k = 0; k < row.length; k++) {
                    row[k] = rs.getObject(k + 1);
                }
                return row;
            }
        }
    }

    /** 改造前的参数绑定，原样保留在这里当基线。 */
    static void bindOld(PreparedStatement pstmt, Object entity, FieldMetaInfo fmi, int sequence) throws Exception {
        Field fd = fmi.getField();
        Class<?> cls = fd.getType();
        Object value = fd.get(entity);
        if (value == null) {
            pstmt.setObject(sequence, null);
            return;
        }
        switch (cls.getSimpleName()) {
            case "int", "Integer" -> pstmt.setInt(sequence, (Integer) value);
            case "String" -> pstmt.setString(sequence, (String) value);
            case "Date" -> pstmt.setTimestamp(sequence, DaoValueUtils.dateToTimestamp((Date) value));
            case "long", "Long" -> pstmt.setLong(sequence, (Long) value);
            case "double", "Double" -> pstmt.setDouble(sequence, (Double) value);
            case "float", "Float" -> pstmt.setFloat(sequence, (Float) value);
            case "short", "Short" -> pstmt.setShort(sequence, (Short) value);
            case "byte", "Byte" -> pstmt.setByte(sequence, (Byte) value);
            case "boolean", "Boolean" -> pstmt.setBoolean(sequence, (Boolean) value);
            default -> pstmt.setObject(sequence, value);
        }
    }

    static Connection open(String url) throws SQLException {
        return DriverManager.getConnection(url, "uw", System.getenv("UW_TEST_MYSQL_PASSWORD"));
    }

    static AllTypes mapWith(String url, String sql) throws Exception {
        try (Connection con = open(url); Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            AllTypes e = new AllTypes();
            DaoReflectUtils.RowMapper.of(emi, rs).mapRow(rs, e);
            return e;
        }
    }

    /** 改造前的实现，原样保留在这里当基线。 */
    static AllTypes mapOld(String url, String sql) throws Exception {
        try (Connection con = open(url); Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            AllTypes e = new AllTypes();
            for (int k = 1; k <= rs.getMetaData().getColumnCount(); k++) {
                FieldMetaInfo fmi = emi.getInfoByColumnName(rs.getMetaData().getColumnLabel(k).toLowerCase());
                if (fmi == null) {
                    continue;
                }
                Field fd = fmi.getField();
                Class<?> cls = fd.getType();
                String c = fmi.getColumnName();
                switch (cls.getSimpleName()) {
                    case "int" -> fd.setInt(e, rs.getInt(c));
                    case "Integer" -> {
                        int v = rs.getInt(c);
                        fd.set(e, rs.wasNull() ? null : v);
                    }
                    case "long" -> fd.setLong(e, rs.getLong(c));
                    case "Long" -> {
                        long v = rs.getLong(c);
                        fd.set(e, rs.wasNull() ? null : v);
                    }
                    case "String" -> fd.set(e, rs.getString(c) == null ? "" : rs.getString(c));
                    case "Date" -> fd.set(e, rs.getTimestamp(c));
                    case "double" -> fd.setDouble(e, rs.getDouble(c));
                    case "Double" -> {
                        double v = rs.getDouble(c);
                        fd.set(e, rs.wasNull() ? null : v);
                    }
                    case "float" -> fd.setFloat(e, rs.getFloat(c));
                    case "Float" -> {
                        float v = rs.getFloat(c);
                        fd.set(e, rs.wasNull() ? null : v);
                    }
                    case "short" -> fd.setShort(e, rs.getShort(c));
                    case "Short" -> {
                        short v = rs.getShort(c);
                        fd.set(e, rs.wasNull() ? null : v);
                    }
                    case "byte" -> fd.setByte(e, rs.getByte(c));
                    case "Byte" -> {
                        byte v = rs.getByte(c);
                        fd.set(e, rs.wasNull() ? null : v);
                    }
                    case "boolean" -> fd.setBoolean(e, rs.getBoolean(c));
                    case "Boolean" -> {
                        boolean v = rs.getBoolean(c);
                        fd.set(e, rs.wasNull() ? null : v);
                    }
                    default -> fd.set(e, rs.getObject(c));
                }
            }
            return e;
        }
    }

    static void assertSameFields(AllTypes actual, AllTypes expected) {
        for (Field f : AllTypes.class.getDeclaredFields()) {
            f.setAccessible(true);
            try {
                Object a = f.get(actual);
                Object b = f.get(expected);
                // 时间字段只比毫秒：新的实现里是 java.util.Date，旧实现里是 Timestamp
                if (a instanceof Date da && b instanceof Date db) {
                    assertThat(da.getTime()).as(f.getName()).isEqualTo(db.getTime());
                } else {
                    assertThat(a).as(f.getName()).isEqualTo(b);
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @TableMeta(tableName = "row_mapper_test", tableType = "table")
    static class AllTypes {

        @ColumnMeta(columnName = "id", dataType = "long", primaryKey = true)
        private long id;
        @ColumnMeta(columnName = "i_int", dataType = "int")
        private int iInt;
        @ColumnMeta(columnName = "i_integer", dataType = "Integer")
        private Integer iInteger;
        @ColumnMeta(columnName = "l_int", dataType = "long")
        private long lInt;
        @ColumnMeta(columnName = "l_integer", dataType = "Long")
        private Long lInteger;
        @ColumnMeta(columnName = "str", dataType = "String")
        private String str;
        @ColumnMeta(columnName = "create_time", dataType = "Date")
        private Date createTime;
        @ColumnMeta(columnName = "date_time", dataType = "Date")
        private Date dateTime;
        @ColumnMeta(columnName = "null_time", dataType = "Date")
        private Date nullTime;
        @ColumnMeta(columnName = "d_double", dataType = "double")
        private double dDouble;
        @ColumnMeta(columnName = "d_box", dataType = "Double")
        private Double dBox;
        @ColumnMeta(columnName = "f_float", dataType = "float")
        private float fFloat;
        @ColumnMeta(columnName = "f_box", dataType = "Float")
        private Float fBox;
        @ColumnMeta(columnName = "s_short", dataType = "short")
        private short sShort;
        @ColumnMeta(columnName = "s_box", dataType = "Short")
        private Short sBox;
        @ColumnMeta(columnName = "b_byte", dataType = "byte")
        private byte bByte;
        @ColumnMeta(columnName = "b_box", dataType = "Byte")
        private Byte bBox;
        @ColumnMeta(columnName = "b_bool", dataType = "boolean")
        private boolean bBool;
        @ColumnMeta(columnName = "bool_box", dataType = "Boolean")
        private Boolean boolBox;
        @ColumnMeta(columnName = "obj", dataType = "Object")
        private Object obj;
        @ColumnMeta(columnName = "l_integer_key", dataType = "Date")
        private Date lIntegerKey;
        private String notMappedField;

        public long getId() {
            return id;
        }

        public int getIInt() {
            return iInt;
        }

        public Long getLInt() {
            return lInt;
        }

        public String getStr() {
            return str;
        }

        public Date getCreateTime() {
            return createTime;
        }

        public Date getDateTime() {
            return dateTime;
        }

        public Date getNullTime() {
            return nullTime;
        }

        public Date getLIntegerKey() {
            return lIntegerKey;
        }

        public Object getObj() {
            return obj;
        }

        public String getNotMappedField() {
            return notMappedField;
        }
    }
}
