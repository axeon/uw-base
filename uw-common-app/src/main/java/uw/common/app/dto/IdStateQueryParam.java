package uw.common.app.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import uw.dao.annotation.QueryMeta;
import uw.common.dto.QueryParam;

import java.io.Serializable;
import java.util.Map;

/**
 * 基于 ID 与状态的查询参数。
 * <p>
 * 在 {@link IdQueryParam} 基础上增加 state/states/stateGte/stateLte/stateGt/stateLt 状态过滤字段，
 * 不带鉴权信息，适用于无租户隔离、需状态过滤的通用查询；可变参数构造器不带状态值时，states 按未设置处理。
 * </p>
 */
public class IdStateQueryParam extends QueryParam<IdStateQueryParam> {


    /**
     * ID。
     */
    @QueryMeta(expr = "id=?")
    @Schema(title = "ID", description = "ID")
    private Serializable id;

    /**
     * 数组ID。
     */
    @QueryMeta(expr = "id in (?)")
    @Schema(title = "ID数组", description = "ID数组，可同时匹配多个。")
    private Serializable[] ids;

    /**
     * 单一状态匹配。
     */
    @QueryMeta(expr = "state=?")
    @Schema(title = "状态", description = "状态，可同时匹配多个状态。")
    private Integer state;

    /**
     * 多状态匹配。
     */
    @QueryMeta(expr = "state in (?)")
    @Schema(title = "状态数组", description = "状态，可同时匹配多个状态。")
    private Integer[] states;

    /**
     * 大于等于状态值。
     */
    @QueryMeta(expr = "state>=?")
    @Schema(title = "大于等于状态值", description = "大于等于状态值")
    private Integer stateGte;

    /**
     * 小于等于状态值。
     */
    @QueryMeta(expr = "state<=?")
    @Schema(title = "小于等于状态值", description = "小于等于状态值")
    private Integer stateLte;

    /**
     * 大于状态值。
     */
    @QueryMeta(expr = "state>?")
    @Schema(title = "大于状态值", description = "大于状态值")
    private Integer stateGt;

    /**
     * 小于状态值。
     */
    @QueryMeta(expr = "state<?")
    @Schema(title = "小于状态值", description = "小于状态值")
    private Integer stateLt;

    /**
     * 构造器。
     */
    public IdStateQueryParam() {
    }


    /**
     * 指定id,state的构造器。
     * 如果不在web环境下运行，将会抛错。
     *
     * @param id
     * @param state
     */
    public IdStateQueryParam(Serializable id, Integer state) {
        this.id = id;
        this.state = state;
    }

    /**
     * 指定id,states的构造器。
     * 如果不在web环境下运行，将会抛错。
     *
     * @param id
     * @param states
     */
    public IdStateQueryParam(Serializable id, Integer... states) {
        this.id = id;
        this.states = states.length == 0 ? null : states;
    }

    /**
     * 指定id,state的构造器。
     * 如果不在web环境下运行，将会抛错。
     *
     * @param ids
     * @param state
     */
    public IdStateQueryParam(Serializable[] ids, Integer state) {
        this.ids = ids;
        this.state = state;
    }

    /**
     * 指定id,states的构造器。
     * 如果不在web环境下运行，将会抛错。
     *
     * @param ids
     * @param states
     */
    public IdStateQueryParam(Serializable[] ids, Integer... states) {
        this.ids = ids;
        this.states = states.length == 0 ? null : states;
    }

    /**
     * 允许的排序属性。
     * key:排序名 value:排序字段
     *
     * @return
     */
    @Override
    public Map<String, String> ALLOWED_SORT_PROPERTY() {
        return Map.of("id", "id");
    }


    /**
     * 获取ID。
     */
    public Serializable getId() {
        return this.id;
    }

    /**
     * 设置ID。
     */
    public void setId(Serializable id) {
        this.id = id;
    }

    /**
     * 设置ID链式调用。
     */
    public IdStateQueryParam id(Serializable id) {
        setId(id);
        return this;
    }

    /**
     * 获取数组ID。
     */
    public Serializable[] getIds() {
        return this.ids;
    }

    /**
     * 设置数组ID。
     */
    public void setIds(Serializable[] ids) {
        this.ids = ids;
    }

    /**
     * 设置数组ID链式调用。
     */
    public IdStateQueryParam ids(Serializable[] ids) {
        setIds(ids);
        return this;
    }

    /**
     * 获取状态。
     *
     * @return
     */
    public Integer getState() {
        return state;
    }

    /**
     * 设置状态。
     *
     * @param state
     */
    public void setState(Integer state) {
        this.state = state;
    }

    /**
     * 设置state。
     *
     * @param state
     * @return
     */
    public IdStateQueryParam state(Integer state) {
        this.state = state;
        return this;
    }

    /**
     * 获取状态。
     *
     * @return
     */
    public Integer[] getStates() {
        return states;
    }

    /**
     * 设置状态。
     *
     * @param states
     */
    public void setStates(Integer[] states) {
        this.states = states;
    }

    /**
     * 设置状态。
     *
     * @param states
     */
    public IdStateQueryParam states(Integer[] states) {
        this.states = states;
        return this;
    }

    /**
     * 获取大于等于。
     */
    public Integer getStateGte() {
        return this.stateGte;
    }

    /**
     * 设置大于等于。
     */
    public void setStateGte(Integer stateGte) {
        this.stateGte = stateGte;
    }

    /**
     * 设置大于等于。
     */
    public IdStateQueryParam stateGte(Integer stateGte) {
        setStateGte(stateGte);
        return this;
    }

    /**
     * 获取小于等于。
     */
    public Integer getStateLte() {
        return this.stateLte;
    }

    /**
     * 设置小于等于。
     */
    public void setStateLte(Integer stateLte) {
        this.stateLte = stateLte;
    }

    /**
     * 设置小于等于。
     */
    public IdStateQueryParam stateLte(Integer stateLte) {
        setStateLte(stateLte);
        return this;
    }

    /**
     * 获取大于。
     */
    public Integer getStateGt() {
        return this.stateGt;
    }

    /**
     * 设置大于。
     */
    public void setStateGt(Integer stateGt) {
        this.stateGt = stateGt;
    }

    /**
     * 设置大于。
     */
    public IdStateQueryParam stateGt(Integer stateGt) {
        setStateGt(stateGt);
        return this;
    }

    /**
     * 获取小于。
     */
    public Integer getStateLt() {
        return this.stateLt;
    }

    /**
     * 设置小于。
     */
    public void setStateLt(Integer stateLt) {
        this.stateLt = stateLt;
    }

    /**
     * 设置小于。
     */
    public IdStateQueryParam stateLt(Integer stateLt) {
        setStateLt(stateLt);
        return this;
    }

}
