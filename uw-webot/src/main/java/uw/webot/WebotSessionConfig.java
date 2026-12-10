package uw.webot;

import uw.webot.profile.WebotDeviceProfile;
import uw.webot.proxy.WebotProxyEndpoint;

/**
 * 打开会话的配置。
 *
 * @param instanceKey  实例标识：决定设备档案与证据归档目录
 * @param profile      设备档案，为 null 时按实例标识生成
 * @param proxy        代理，为 null 时直连
 * @param storageState 已保存的登录态（storageState JSON），为 null 时从干净的环境开始
 * @author axeon
 * @since 1.0.25
 */
public record WebotSessionConfig(String instanceKey, WebotDeviceProfile profile, WebotProxyEndpoint proxy, String storageState) {

}
