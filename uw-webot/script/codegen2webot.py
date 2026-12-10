#!/usr/bin/env python3
"""把 Playwright 录制器（codegen，--target java 或 java-junit）生成的 Java 脚本转成 uw-webot 的写法。

用法：
    python3 codegen2webot.py 录制得到的.java                  # 结果打到标准输出
    python3 codegen2webot.py 录制得到的.java -o 转换后.java   # 写文件
    python3 codegen2webot.py 录制得到的.java --timeout 20    # 等待的上限（秒），默认 15

只看 page.xxx 的语句，测试类的骨架全部丢掉。对应关系：
    page.navigate(url)                        tab.execStep("打开 <地址>", p -> p.navigate(url))
    locator("css").click / fill / press       WebotHuman.click / fill / press(tab, "css", ...)
    locator("css").selectOption("x")          WebotHuman.select(tab, "css", "x")
    locator("css").setInputFiles(...)         WebotHuman.upload(tab, "css", Path.of(...))
    getByRole(...) 这类定位                    原样保留，写成 p -> p.getByRole(...) 当目标
    assertThat(...).isVisible() 等断言         WebotAwait.visible / hidden / textPresent / until
    hover、check、dblclick 等其他动作           tab.exec(p -> 原语句，page 换成 p)
    触发了下载                                 tab.download(selector, Path.of("download"), timeout)
    弹出新窗口、系统弹窗                       转里面的动作，再留一行注释说明要手工处理什么
    转不了的语句                               留成 // TODO 注释，数量在文件末尾汇总

转出来的是方法体，外面自己套：
    try (WebotSession session = WebotManager.open(instanceKey)) { ... }

需要 Python 3.8+，不依赖第三方包。
"""
import argparse
import re
import sys
from urllib.parse import urlsplit

INDENT = '    '
DEFAULT_TIMEOUT = 15
STRING = r'"(?:[^"\\]|\\.)*"'
DOWNLOAD_FILE = 'download'


# ---------------------------------------------------------------- 切分

def split_statements(text):
    """取出录制下来的语句，丢掉测试骨架。

    分号在字符串之外、圆括号配平处才算语句结束。语句记下它所在的花括号深度：库模式是 类 { main { 语句 } }，
    JUnit 模式是 类 { test { 语句 } }，lambda 体（弹出新窗口、下载）再深一层。以 page 开头的语句所在的最浅深度
    就是方法体，只取这一层的。行注释丢掉。
    """
    found, buf = [], []
    paren = brace = 0
    i, n = 0, len(text)
    while i < n:
        c = text[i]
        if c == '"':
            j = i + 1
            while j < n and text[j] != '"':
                j += 2 if text[j] == '\\' else 1
            buf.append(text[i:j + 1])
            i = j + 1
            continue
        if c == '/' and text[i + 1:i + 2] == '/':
            i = text.find('\n', i)
            i = n if i < 0 else i
            continue
        if c == '(':
            paren += 1
        elif c == ')':
            paren -= 1
        elif c == '{':
            brace += 1
            # 类、方法、try 的左花括号：前面是测试骨架，丢掉（lambda 的左花括号前面是 ->，要留着）
            if paren == 0 and not ''.join(buf).rstrip().endswith('->'):
                buf = []
                i += 1
                continue
        elif c == '}':
            brace -= 1
        elif c == ';' and paren == 0:
            statement = ''.join(buf).strip()
            if statement:
                found.append((brace, statement))
            buf = []
            i += 1
            continue
        buf.append(c)
        i += 1
    on_page = [depth for depth, statement in found if re.match(r'page\d*\.', statement)]
    body = on_page[0] if on_page else 0
    return [statement for depth, statement in found if depth == body]


def one_line(statement):
    """折行的语句并成一行：字符串之外的连续空白压成一个空格。"""
    parts = []

    def hold(match):
        parts.append(match.group(0))
        return '\x00%d\x00' % (len(parts) - 1)

    flat = re.sub(r'\s+', ' ', re.sub(STRING, hold, statement)).strip()
    flat = flat.replace(' )', ')').replace('( ', '(').replace(' .', '.')
    return re.sub('\x00(\\d+)\x00', lambda m: parts[int(m.group(1))], flat)


def split_calls(expr):
    """调用链拆成 [(方法, 参数)]。page.locator("#a").getByText("b") -> [('locator', '"#a"'), ('getByText', '"b"')]，
    开头的对象名丢掉；没有对象名（navigate("url")）也行。"""
    head = re.match(r'\s*\w+(?=\s*\.)', expr)
    calls, i, n = [], head.end() if head else 0, len(expr)
    # 点可有可无：链里第一个调用前面没有点
    dot = re.compile(r'\s*\.?\s*(\w+)\s*\(')
    while i < n:
        m = dot.match(expr, i)
        if not m:
            if not expr[i:].strip():
                break
            raise ValueError('看不懂的调用链：%s' % expr[i:].strip())
        depth, j = 1, m.end()
        while j < n and depth:
            c = expr[j]
            if c == '"':
                k = j + 1
                while k < n and expr[k] != '"':
                    k += 2 if expr[k] == '\\' else 1
                j = k
            elif c == '(':
                depth += 1
            elif c == ')':
                depth -= 1
            j += 1
        calls.append((m.group(1), expr[m.end():j - 1].strip()))
        i = j
    return calls


def unquote(literal):
    """Java 字符串字面量 -> 文本。"""
    body = literal[1:-1]
    return re.sub(r'\\(.)', lambda m: {'n': '\n', 't': '\t'}.get(m.group(1), m.group(1)), body)


def escape(text):
    """文本 -> Java 字符串字面量的内容（不带引号）。"""
    return text.replace('\\', '\\\\').replace('"', '\\"').replace('\n', '\\n')


def quote(text):
    """文本 -> Java 字符串字面量。"""
    return '"' + escape(text) + '"'


def strings_in(args):
    """参数里的全部字符串字面量（已去引号）。"""
    return [unquote(m.group(0)) for m in re.finditer(STRING, args)]


def build(obj, calls):
    """把调用链拼回 Java 表达式。"""
    return obj + ''.join('.%s(%s)' % (name, args) for name, args in calls)


# ---------------------------------------------------------------- 转换

class Converter:

    def __init__(self, tab, timeout):
        self.tab = tab
        self.duration = 'Duration.ofSeconds(%d)' % timeout
        self.tabs = {'page': tab}
        self.todos = []

    def page_tab(self, page):
        """录制器给的页面别名 -> 页签变量名：page 是主页签，page1、page2 是之后开的页签。"""
        return self.tabs.setdefault(page, self.tab + page[4:])

    def target(self, calls):
        """定位链 -> 目标参数。只有一个 locator("css") 时直接给选择器，否则给 p -> ... 的函数。"""
        if len(calls) == 1 and calls[0][0] == 'locator' and re.fullmatch(STRING, calls[0][1]):
            return calls[0][1]
        return 'p -> ' + build('p', calls)

    def convert(self, statement, pad):
        """转一条语句，返回输出行。"""
        s = one_line(statement)
        # 主页签由转换结果的开头给出；录制器后来开的页面（Page page1 = context.newPage()）对应新页签
        m = re.fullmatch(r'Page (\w+) = context\.newPage\(\)', s)
        if m:
            if m.group(1) == 'page':
                return []
            return [pad + 'WebotTab %s = session.newTab();' % self.page_tab(m.group(1))]
        # 点了之后弹出新窗口：转里面那一下点击，并说明弹出窗口要手工处理
        m = re.fullmatch(r'(?:Page (\w+) = )?(\w+)\.waitForPopup\(\(\) -> \{(.*)\}\)', s)
        if m:
            popup = self.page_tab(m.group(1)) if m.group(1) else None
            note = '，录制器里叫 %s' % m.group(1) if m.group(1) else ''
            lines = self.convert(m.group(3).strip().rstrip(';'), pad)
            lines.append(pad + self.todo(
                '这一下弹出了新窗口%s。webot 的页签不接管弹出的窗口：看它的地址，用下面的新页签打开；'
                '或者在一个代码块里用 p.waitForPopup(...) 处理' % note))
            # 录制器之后会接着记 page1.xxx，这里给它一个页签，地址由人填
            if popup:
                lines.append(pad + 'WebotTab %s = session.newTab();   // 再写 %s.execStep("打开 …", p -> p.navigate(弹出窗口的地址));'
                             % (popup, popup))
            return lines
        # 点了之后触发下载
        m = re.fullmatch(r'(?:Download (\w+) = )?(\w+)\.waitForDownload\(\(\) -> \{(.*)\}\)', s)
        if m:
            variable, tab, inner = m.group(1) or DOWNLOAD_FILE, self.page_tab(m.group(2)), one_line(m.group(3)).strip().rstrip(';')
            click = re.fullmatch(r'(\w+)\.(.+)', inner)
            try:
                calls = split_calls(click.group(1) + '.' + click.group(2))
                selector = self.target(calls[:-1])
            except ValueError:
                return [pad + self.todo('这一下触发了下载，改成 tab.download(选择器, 保存位置, 超时)：' + inner)]
            if selector.startswith('"'):
                return [pad + 'Path %s = %s.download(%s, Path.of("%s"), %s);' % (
                    variable, tab, selector, DOWNLOAD_FILE, self.duration)]
            # tab.download 只收 CSS 选择器；getByRole 这类目标先落成元素再点会拿不到下载对象，只能人来改
            return [pad + self.todo('这一下触发了下载，但目标不是简单选择器（%s）。tab.download 只收 CSS 选择器：'
                                    '把目标改写成选择器填到下面' % selector),
                    pad + 'Path %s = %s.download("<选择器>", Path.of("%s"), %s);' % (variable, tab, DOWNLOAD_FILE, self.duration)]
        # 系统弹窗
        if re.match(r'\w+\.onceDialog\(', s):
            return [pad + self.todo('这里出现了系统弹窗。webot 没有封装，按需要在动作之前写：'
                                    '%s.exec(p -> p.onDialog(d -> d.accept()));' % self.tab)]
        # page.xxx
        m = re.fullmatch(r'(\w+)\.(.+)', s)
        if m and m.group(1) in self.tabs:
            page, rest = m.group(1), m.group(2)
            tab = self.page_tab(page)
            try:
                calls = split_calls(rest)
            except ValueError:
                return [pad + self.todo(s)]
            return self.convert_call(tab, calls, pad)
        # 断言
        # 两种形态分开匹配：定位链里有嵌套括号，把 .not() 写成可选会被贪婪匹配吞进定位链
        m = re.fullmatch(r'assertThat\((\w+)\.(.*)\)\.not\(\)\.(\w+)\((.*)\)', s)
        negated = True
        if not m:
            m = re.fullmatch(r'assertThat\((\w+)\.(.*)\)\.(\w+)\((.*)\)', s)
            negated = False
        if m and m.group(1) in self.tabs:
            return self.convert_assert(m.group(1), m.group(2), negated, m.group(3), m.group(4), pad, s)
        # 测试骨架：丢掉
        if s == '}' or re.match(r'(import\b|package\b|public\b|@|try \(|Browser\b|BrowserContext\b|context\.|playwright\.)', s):
            return []
        return [pad + self.todo(s)]

    def todo(self, text):
        self.todos.append(text)
        return '// TODO ' + text

    def convert_call(self, tab, calls, pad):
        action, args = calls[-1]
        chain = calls[:-1]
        if not chain:
            return self.convert_page_call(tab, action, args, pad)
        target = self.target(chain)
        raw = '%s.exec(p -> %s);' % (tab, build('p', calls))
        if action == 'click' and not args:
            return [pad + 'WebotHuman.click(%s, %s);' % (tab, target)]
        if action == 'fill' and re.fullmatch(STRING, args):
            return [pad + 'WebotHuman.fill(%s, %s, %s);' % (tab, target, args)]
        if action == 'press' and re.fullmatch(STRING, args):
            return [pad + 'WebotHuman.press(%s, %s);' % (tab, args)]
        if action == 'selectOption' and re.fullmatch(STRING, args):
            return [pad + 'WebotHuman.select(%s, %s, %s);' % (tab, target, args)]
        if action == 'setInputFiles':
            files = strings_in(args)
            if files:
                return [pad + 'WebotHuman.upload(%s, %s, %s);' % (tab, target, ', '.join('Path.of(%s)' % quote(f) for f in files))]
        # hover、check、uncheck、带修饰键或点了多次的 click 等：原样放进代码块
        return [pad + raw]

    def convert_page_call(self, tab, action, args, pad):
        """不落在某个元素上的调用：navigate、reload、waitForSelector……"""
        if action == 'navigate' and re.fullmatch(STRING, args):
            url = unquote(args)
            where = urlsplit(url)
            return [pad + '%s.execStep("打开 %s", p -> p.navigate(%s));' % (
                tab, escape(where.netloc + where.path), args)]
        if action == 'close' and not args:
            return [pad + '%s.close();' % tab]
        if action == 'waitForSelector' and re.fullmatch(STRING, args):
            return [pad + 'WebotAwait.visible(%s, %s, %s);' % (tab, args, self.duration)]
        if action == 'waitForURL' and re.fullmatch(STRING, args):
            return [pad + 'WebotAwait.urlContains(%s, %s, %s);' % (tab, args, self.duration)]
        if action in ('waitForTimeout', 'waitForLoadState', 'waitForNavigation') and re.fullmatch(r'\d*', args):
            return [pad + '// 录制器记的 %s(%s)：webot 的点击输入自带节奏，一般不需要；要等条件用 WebotAwait' % (action, args)]
        return [pad + '%s.exec(p -> p.%s(%s));' % (tab, action, args)]

    def convert_assert(self, page, locator, negated, method, args, pad, raw):
        tab = self.page_tab(page)
        chain = split_calls(page + '.' + locator)
        if method == 'isVisible' and not args:
            target = self.target(chain)
            if target.startswith('"'):
                # 选择器可以直接给 WebotAwait.visible / hidden
                return [pad + 'WebotAwait.%s(%s, %s, %s);' % ('hidden' if negated else 'visible', tab, target, self.duration)]
            # getByRole 这类定位只能写成条件：元素不存在时 isVisible 返回 false，不抛异常
            check = build('p', chain) + '.isVisible()'
            return [pad + 'WebotAwait.until(%s, %s, p -> %s, %s);' % (
                tab, quote(('not ' if negated else '') + 'isVisible'), '!(%s)' % check if negated else check, self.duration)]
        if method in ('hasText', 'containsText') and re.fullmatch(STRING, args) and not negated:
            return [pad + 'WebotAwait.textPresent(%s, %s, %s);' % (tab, args, self.duration)]
        # 其余断言方法有的在 Locator 上没有（hasValue、isEmpty 只存在于断言类），换成等价的 Playwright 调用；
        # 元素不存在时这些调用抛异常，WebotAwait.until 按未满足处理
        element = build('p', chain)
        condition = None
        if method == 'isChecked' and not args:
            condition = element + '.isChecked()'
        elif method == 'isEnabled' and not args:
            condition = element + '.isEnabled()'
        elif method == 'hasValue' and re.fullmatch(STRING, args):
            condition = element + '.inputValue().equals(%s)' % args
        elif method == 'hasCount' and re.fullmatch(r'\d+', args):
            condition = element + '.count() == %s' % args
        elif method == 'isEmpty' and not args:
            condition = 'Boolean.TRUE.equals(%s.evaluate("e => ((e.value === undefined ? \\\"\\\" : e.value) || e.textContent || \\\"\\\").length === 0"))' % element
        if condition:
            if negated:
                condition = '!(%s)' % condition
            return [pad + 'WebotAwait.until(%s, %s, p -> %s, %s);' % (
                tab, quote(('not ' if negated else '') + method), condition, self.duration)]
        return [pad + self.todo(raw)]

    def body(self, text):
        lines = ['// 由 codegen2webot.py 转换，放进 try (WebotSession session = WebotManager.open(instanceKey)) { ... } 里面。',
                 '// 用到什么导入什么：uw.webot.WebotManager / WebotSession / WebotTab、uw.webot.human.WebotHuman / WebotAwait、',
                 '// java.nio.file.Path、java.time.Duration。',
                 INDENT + 'WebotTab %s = session.mainTab();' % self.tab]
        for statement in split_statements(text):
            try:
                lines.extend(self.convert(statement, INDENT))
            except ValueError:
                lines.append(INDENT + self.todo(one_line(statement)))
        if self.todos:
            lines.append('// 共 %d 处要手工处理（上面标了 TODO）。' % len(self.todos))
        return '\n'.join(lines) + '\n'


def main():
    parser = argparse.ArgumentParser(description='Playwright codegen 的 Java 脚本 -> uw-webot 写法')
    parser.add_argument('source', help='录制器生成的 .java 文件，- 表示标准输入')
    parser.add_argument('-o', '--output', help='输出文件，默认打到标准输出')
    parser.add_argument('--timeout', type=int, default=DEFAULT_TIMEOUT, help='等待上限（秒），默认 15')
    parser.add_argument('--tab', default='tab', help='主页签的变量名，默认 tab')
    args = parser.parse_args()
    text = sys.stdin.read() if args.source == '-' else open(args.source, encoding='utf-8').read()
    result = Converter(args.tab, args.timeout).body(text)
    if args.output:
        with open(args.output, 'w', encoding='utf-8') as f:
            f.write(result)
        print('已写入 %s' % args.output, file=sys.stderr)
    else:
        sys.stdout.write(result)


if __name__ == '__main__':
    main()
