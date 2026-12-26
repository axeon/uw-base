package uw.common.app.dto;

import org.junit.jupiter.api.Test;
import uw.dao.util.QueryParamUtils;
import uw.dao.vo.QueryParamResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * IdStateQueryParam 的状态区间字段拼成的 where 条件：开区间（stateGt/stateLt）与闭区间（stateGte/stateLte）各自对应比较运算符，未设置的字段不进条件。
 */
class IdStateQueryParamTest {

    /**
     * stateGt/stateLt 拼成开区间比较，参数顺序与条件顺序一致。
     */
    @Test
    void parseQueryParam_stateGtAndStateLt() {
        QueryParamResult result = QueryParamUtils.parseQueryParam(new IdStateQueryParam().stateGt(0).stateLt(3));

        assertThat(result.getSql().toString()).isEqualTo(" where 1=1 and state>? and state<?");
        assertThat(result.getParamList()).containsExactly(0, 3);
    }

    /**
     * stateGte/stateLte 仍是闭区间比较，与新增的开区间字段互不影响。
     */
    @Test
    void parseQueryParam_stateGteAndStateLte() {
        QueryParamResult result = QueryParamUtils.parseQueryParam(new IdStateQueryParam().stateGte(-1).stateLte(1));

        assertThat(result.getSql().toString()).isEqualTo(" where 1=1 and state>=? and state<=?");
        assertThat(result.getParamList()).containsExactly(-1, 1);
    }

    /**
     * 只设 id 与 state 时，四个区间字段都不进条件。
     */
    @Test
    void parseQueryParam_withoutStateRange() {
        QueryParamResult result = QueryParamUtils.parseQueryParam(new IdStateQueryParam().id(100L).state(1));

        assertThat(result.getSql().toString()).isEqualTo(" where 1=1 and id=? and state=?");
        assertThat(result.getParamList()).containsExactly(100L, 1);
    }
    /**
     * 可变参数构造器不带状态值时，states 按未设置处理，不拼出没有绑定值的 state in (?)。
     */
    @Test
    void parseQueryParam_varargsWithoutStates() {
        QueryParamResult result = QueryParamUtils.parseQueryParam(new IdStateQueryParam(100L));

        assertThat(result.getSql().toString()).isEqualTo(" where 1=1 and id=?");
        assertThat(result.getParamList()).containsExactly(100L);
    }
}
