#!/usr/bin/env python3
"""导出 uw-base 集成测试所需的 dev 中间件凭据。

用法（先取凭据再跑测试，密码只进当前 shell 的环境变量，不落日志）：

    eval "$(script/test-env.py)" && mvn test

凭据来源：IDE 运行配置 `<工作区根>/.idea/workspace.xml` 的 NACOS_* 环境变量（工作区根默认取本仓的上上级（backend/uw-base 的布局），
可用环境变量 UW_WORKSPACE_XML 指定文件），登录 nacos 后从 dev 各服务的配置里取连接块中的密码：

    UW_TEST_MYSQL_PASSWORD      10.0.0.10:3308   取自 uw-auth-center（用户 uw）
    UW_TEST_MYSQL_ROOT_PASSWORD 10.0.0.10:3308   取自 uw-mydb-center（用户 root）
    UW_TEST_REDIS_PASSWORD      10.0.0.10:6380   取自 uw-auth-center
    UW_TEST_RABBITMQ_PASSWORD   10.0.0.10:5672   取自 uw-task-center（用户 rabbit）
    UW_TEST_ES_PASSWORD         10.0.0.10:9200   取自 uw-ops-center（用户 elastic）

同时导出 NACOS_SERVER / NACOS_USERNAME / NACOS_PASSWORD / NACOS_NAMESPACE 与 LOG_ES_SERVER（uw-task 等测试要用）。
某项取不到时不导出该项，对应模块的集成测试会跳过并在结尾列出。
"""
import json
import os
import re
import sys
import urllib.parse
import urllib.request

# 各中间件：环境变量名 → (取哪个配置, 该配置里含此端口的那一段)
TARGETS = [
    ('UW_TEST_MYSQL_PASSWORD', 'uw-auth-center', '3308'),
    ('UW_TEST_MYSQL_ROOT_PASSWORD', 'uw-mydb-center', '3308'),
    ('UW_TEST_REDIS_PASSWORD', 'uw-auth-center', '6380'),
    ('UW_TEST_RABBITMQ_PASSWORD', 'uw-task-center', '5672'),
    ('UW_TEST_ES_PASSWORD', 'uw-ops-center', '9200'),
]


def main():
    xml = os.environ.get('UW_WORKSPACE_XML') or os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', '.idea', 'workspace.xml')
    try:
        content = open(xml, encoding='utf-8').read()
    except OSError as e:
        print('echo "test-env: 找不到 IDE 运行配置 %s（可用 UW_WORKSPACE_XML 指定）: %s" >&2' % (xml, e.strerror))
        return 1
    env = dict(re.findall(r'name="(NACOS_[A-Z]+)" value="([^"]*)"', content))
    missing = [k for k in ('NACOS_SERVER', 'NACOS_USERNAME', 'NACOS_PASSWORD', 'NACOS_NAMESPACE') if k not in env]
    if missing:
        print('echo "test-env: %s 缺少 %s" >&2' % (xml, '、'.join(missing)))
        return 1

    base = 'http://' + env['NACOS_SERVER'] + '/nacos'
    # 直连内网，不走系统代理。
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def call(path, data=None):
        request = urllib.request.Request(base + path, data=urllib.parse.urlencode(data).encode() if data else None)
        return json.loads(opener.open(request, timeout=20).read().decode())

    try:
        token = call('/v3/auth/user/login', {'username': env['NACOS_USERNAME'], 'password': env['NACOS_PASSWORD']})['accessToken']
    except Exception as e:  # noqa: BLE001 - 登录失败的原因原样提示（不含密码）
        print('echo "test-env: nacos 登录失败 %s: %s" >&2' % (env['NACOS_SERVER'], e))
        return 1

    found = {}
    for name, data_id, port in TARGETS:
        query = urllib.parse.urlencode({'dataId': data_id, 'groupName': 'DEFAULT_GROUP', 'namespaceId': env['NACOS_NAMESPACE'], 'accessToken': token})
        try:
            lines = call('/v3/admin/cs/config?' + query)['data']['content'].split('\n')
        except Exception as e:  # noqa: BLE001
            print('echo "test-env: 读取配置 %s 失败: %s" >&2' % (data_id, e))
            continue
        # 连接块形如 "url/port 行 → username 行 → password 行"：先找到含目标端口的行，再取其后第一条 password。
        for i, line in enumerate(lines):
            if port in line:
                for follow in lines[i + 1:i + 5]:
                    match = re.match(r'\s*password:\s*(.*?)\s*$', follow)
                    if match:
                        found[name] = match.group(1).strip('"\'')
                        break
                break

    exports = ['export %s=%s' % (k, json.dumps(v)) for k, v in env.items()]
    exports.append('export LOG_ES_SERVER="http://10.0.0.10:9200"')
    exports += ['export %s=%s' % (k, json.dumps(v)) for k, v in found.items()]
    print('\n'.join(exports))
    print('echo "test-env: 已导出 %s%s" >&2' % (
        '、'.join(found) if found else '0 项凭据',
        '；未取到 ' + '、'.join(k for k, _, _ in TARGETS if k not in found) if len(found) < len(TARGETS) else ''))
    return 0


if __name__ == '__main__':
    sys.exit(main())
