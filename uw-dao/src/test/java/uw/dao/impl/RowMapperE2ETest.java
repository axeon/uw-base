package uw.dao.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import uw.common.data.PageList;
import uw.dao.DaoFactory;
import uw.dao.SeqTestApplication;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 从 DaoFactory 的真实入口（连接池、SQL 生成、行映射）读实体，与直连 JDBC 按主键逐行对比。
 * 只读 dev 库的 msc_app。
 */
@EnabledIfEnvironmentVariable(named = "UW_TEST_MYSQL_PASSWORD", matches = ".+")
@SpringBootTest(classes = SeqTestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("seqtest")
class RowMapperE2ETest {

    static final String SQL = "select * from msc_app order by id";

    @Test
    void load_queryForObject_list_matchDirectJdbc() throws Exception {
        DaoFactory daoFactory = DaoFactory.getInstance();
        PageList<TestEntity> page = daoFactory.list(TestEntity.class, SQL, new Object[0], 0, 20, false);
        assertThat(page.size()).isGreaterThan(0);

        Map<Long, Object[]> direct = new HashMap<>();
        try (Connection con = DriverManager.getConnection("jdbc:mysql://10.0.0.10:3308/uw_auth", "uw", System.getenv("UW_TEST_MYSQL_PASSWORD"));
             Statement st = con.createStatement(); ResultSet rs = st.executeQuery(SQL)) {
            while (rs.next()) {
                direct.put(rs.getLong("id"), new Object[]{rs.getTimestamp("create_date"), rs.getTimestamp("modify_date"), rs.getString("app_name"), rs.getInt("app_rank"),
                        rs.getString("remark")});
            }
        }

        for (TestEntity entity : page) {
            Object[] row = direct.get(entity.getId());
            assertThat(entity.getCreateDate().getClass()).as("时间字段的运行时类型").isEqualTo(Date.class);
            assertThat(entity.getCreateDate().getTime()).as("create_date, id=" + entity.getId()).isEqualTo(((Date) row[0]).getTime());
            assertThat(millis(entity.getModifyDate())).as("modify_date, id=" + entity.getId()).isEqualTo(millis((Date) row[1]));
            assertThat(entity.getAppName()).isEqualTo(row[2]);
            assertThat(entity.getAppRank()).isEqualTo(row[3]);
            assertThat(entity.getRemark()).isEqualTo(row[4] == null ? "" : row[4]);
        }

        long firstId = page.get(0).getId();
        TestEntity loaded = daoFactory.load(TestEntity.class, firstId);
        assertThat(loaded).isNotNull();
        assertThat(loaded.getCreateDate().getClass()).isEqualTo(Date.class);
        assertThat(loaded.getCreateDate().getTime()).isEqualTo(page.get(0).getCreateDate().getTime());
        assertThat(loaded.getAppName()).isEqualTo(page.get(0).getAppName());

        TestEntity single = daoFactory.queryForObject(TestEntity.class, "select * from msc_app where id = ?", new Object[]{firstId});
        assertThat(single).isNotNull();
        assertThat(single.getCreateDate().getClass()).isEqualTo(Date.class);
        assertThat(single.getCreateDate().getTime()).isEqualTo(loaded.getCreateDate().getTime());
        assertThat(single.getAppName()).isEqualTo(loaded.getAppName());
    }

    static Long millis(Date date) {
        return date == null ? null : date.getTime();
    }

}
