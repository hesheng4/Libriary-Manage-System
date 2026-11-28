#!/usr/bin/env python3
"""M4 预约接口冒烟测试。"""
import datetime
import json
import re
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import http.cookiejar

V1 = 'http://127.0.0.1:8080/library/api/v1'
OLD = 'http://127.0.0.1:8080/library/api'
MYSQL = r'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe'


class Client:
    def __init__(self):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def request(self, method, path, body=None, base=V1):
        data = None
        headers = {}
        if body is not None:
            data = json.dumps(body).encode('utf-8')
            headers['Content-Type'] = 'application/json'
        req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
        try:
            with self.opener.open(req) as r:
                raw = r.read().decode('utf-8')
                return r.status, (json.loads(raw) if raw else None)
        except urllib.error.HTTPError as e:
            raw = e.read().decode('utf-8')
            try:
                return e.code, json.loads(raw)
            except Exception:
                return e.code, raw


def get(client, path, params=None):
    if params:
        path = path + '?' + urllib.parse.urlencode(params)
    return client.request('GET', path)


def solve(question):
    m = re.search(r'(\d+)\s*([+\-x×*])\s*(\d+)', question)
    if not m:
        raise RuntimeError('cannot parse captcha: ' + question)
    a, op, b = int(m.group(1)), m.group(2), int(m.group(3))
    return a + b if op == '+' else a - b if op == '-' else a * b


def captcha(client):
    st, body = client.request('GET', '/auth/captcha')
    if st != 200:
        raise RuntimeError('captcha failed: %s %s' % (st, body))
    item = body['data']
    return item['captchaId'], solve(item['question'])


def login(client, account, password):
    cid, ans = captcha(client)
    return client.request('POST', '/auth/login', {
        'accountId': account, 'password': password,
        'captchaId': cid, 'captchaAnswer': ans
    })


def brief(label, st, body):
    code = ''
    if isinstance(body, dict):
        code = (body.get('error') or {}).get('code') or ''
    print('%-42s %s%s' % (label, st, (' code=' + code) if code else ''))


def check(label, st, body, expected, code=None):
    brief(label, st, body)
    assert st == expected, '%s expected %s got %s: %s' % (label, expected, st, body)
    if code is not None:
        actual = (body.get('error') or {}).get('code') if isinstance(body, dict) else None
        assert actual == code, '%s expected code %s got %s: %s' % (label, code, actual, body)


def mysql(sql):
    cmd = [MYSQL, '-uroot', '-p123580', '--default-character-set=utf8mb4', '-N', '-B', '-D', 'library_db', '-e', sql]
    p = subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', errors='replace')
    if p.returncode != 0:
        raise RuntimeError('mysql failed: ' + p.stderr)
    return p.stdout.strip()


def register_and_authorize(admin, account, username, phone, password):
    client = Client()
    st, body = client.request('POST', '/auth/register', {
        'accountId': account, 'username': username, 'password': password, 'phone': phone
    })
    check('register ' + username, st, body, 201)
    st, body = admin.request('POST', '/authorization/authorize', {'targetId': int(account)}, OLD)
    check('authorize ' + username, st, body, 200)
    st, body = login(client, account, password)
    check('login ' + username, st, body, 200)
    return client


def parse_dt(value):
    return datetime.datetime.strptime(value, '%Y-%m-%d %H:%M:%S')


def main():
    stamp = str(int(time.time() * 1000))
    account_a = '7' + stamp[-11:]
    account_b = '8' + stamp[-11:]
    account_c = '9' + stamp[-11:]
    password = 'reader1234'
    created_books = []
    admin = Client()
    reader_a = None
    reader_b = None
    reader_c = None

    try:
        st, body = get(Client(), '/reservations/mine')
        check('anonymous mine 401', st, body, 401, 'UNAUTHORIZED')

        st, body = login(admin, '100000000000', 'admin123')
        check('root login', st, body, 200)
        assert body['data']['user']['role'] == 'ROOT'

        reader_a = register_and_authorize(admin, account_a, 'M4读者A' + stamp[-4:], '139' + stamp[-8:], password)
        reader_b = register_and_authorize(admin, account_b, 'M4读者B' + stamp[-4:], '138' + stamp[-8:], password)
        reader_c = register_and_authorize(admin, account_c, 'M4读者C' + stamp[-4:], '137' + stamp[-8:], password)

        def create_book(title, isbn):
            st, body = admin.request('POST', '/books', {
                'title': title + stamp, 'author': '预约作者', 'isbn': isbn + stamp, 'totalCopies': 1
            })
            check('create ' + title, st, body, 201)
            assert body['data']['availableCopies'] == 1
            created_books.append(body['data']['bookId'])
            return body['data']['bookId']

        book1 = create_book('M4主流程图书', 'M4A-')
        book3 = create_book('M4排队图书', 'M4C-')
        book2 = create_book('M4过期图书', 'M4B-')

        # 主流程：借走 -> 预约 -> 重复预约 -> 取消 -> 再预约 -> 归还触发通知 -> 借阅完成预约
        st, body = reader_a.request('POST', '/borrows', {'bookId': book1})
        check('A borrow book1', st, body, 201)

        st, body = reader_a.request('POST', '/reservations', {'bookId': book1})
        check('A cannot reserve currently borrowed book 409', st, body, 409, 'ALREADY_BORROWED')

        st, body = reader_b.request('POST', '/reservations', {'bookId': book1})
        check('B reserve book1', st, body, 201)
        res1 = body['data']['reservationId']
        assert body['data']['status'] == 'WAITING'
        assert body['data']['queuePosition'] == 1
        assert body['data']['canCancel'] is True

        st, body = reader_b.request('POST', '/reservations', {'bookId': book1})
        check('duplicate reserve 409', st, body, 409, 'ALREADY_RESERVED')

        st, body = get(reader_b, '/reservations/mine', {'status': 'ACTIVE', 'bookId': book1})
        check('B mine active book1', st, body, 200)
        assert body['data']['total'] == 1 and body['data']['items'][0]['reservationId'] == res1

        st, body = get(reader_b, '/reservations/' + res1)
        check('B own reservation detail', st, body, 200)
        assert body['data']['status'] == 'WAITING'

        st, body = get(reader_a, '/reservations/' + res1)
        check('A other reservation 403', st, body, 403, 'FORBIDDEN')

        st, body = get(reader_a, '/reservations')
        check('reader admin list 403', st, body, 403, 'FORBIDDEN')

        st, body = get(admin, '/reservations', {'accountId': account_b, 'status': 'ALL', 'page': 1, 'size': 10})
        check('admin filter account B', st, body, 200)
        assert body['data']['total'] >= 1
        assert all(item['accountId'] == account_b for item in body['data']['items'])

        st, body = get(admin, '/reservations/' + res1)
        check('admin reservation detail', st, body, 200)

        st, body = reader_a.request('POST', '/reservations/%s/cancel' % res1)
        check('A cancel B reservation 403', st, body, 403, 'FORBIDDEN')

        st, body = reader_b.request('POST', '/reservations/%s/cancel' % res1)
        check('B cancel book1 reservation', st, body, 200)
        assert body['data']['status'] == 'CANCELLED' and body['data']['canCancel'] is False

        st, body = reader_b.request('POST', '/reservations/%s/cancel' % res1)
        check('cancel twice 409', st, body, 409, 'INVALID_STATUS')

        st, body = reader_b.request('POST', '/reservations', {'bookId': book1})
        check('B reserve book1 again', st, body, 201)
        res1b = body['data']['reservationId']
        assert body['data']['queuePosition'] == 1

        st, body = get(reader_a, '/borrows/mine', {'status': 'ACTIVE', 'page': 1, 'size': 10})
        check('A active borrows', st, body, 200)
        rec1 = next(item for item in body['data']['items'] if item['bookId'] == book1)['recordId']
        st, body = reader_a.request('POST', '/borrows/%s/return' % rec1)
        check('A return book1 triggers notify', st, body, 200)

        st, body = get(reader_b, '/reservations/mine', {'status': 'NOTIFIED', 'bookId': book1})
        check('B notified after return', st, body, 200)
        assert body['data']['total'] == 1
        notified = body['data']['items'][0]
        assert notified['reservationId'] == res1b and notified['status'] == 'NOTIFIED'
        assert notified['notifyDate'] and notified['expireDate']
        assert notified['canCancel'] is True
        delta = parse_dt(notified['expireDate']) - parse_dt(notified['notifyDate'])
        assert datetime.timedelta(days=2, hours=23) <= delta <= datetime.timedelta(days=3, hours=1), delta

        st, body = reader_a.request('POST', '/reservations', {'bookId': book1})
        check('reserve available book 409', st, body, 409, 'BOOK_AVAILABLE')

        st, body = reader_b.request('POST', '/borrows', {'bookId': book1})
        check('B borrow notified book', st, body, 201)
        rec_b1 = body['data']['recordId']

        st, body = get(reader_b, '/reservations/' + res1b)
        check('reservation completed after borrow', st, body, 200)
        assert body['data']['status'] == 'COMPLETED' and body['data']['canCancel'] is False

        st, body = reader_b.request('POST', '/borrows/%s/return' % rec_b1)
        check('B return book1', st, body, 200)

        # 排队位置：A 借走，B/C 依次预约
        st, body = reader_a.request('POST', '/borrows', {'bookId': book3})
        check('A borrow queue book', st, body, 201)
        rec_a3 = body['data']['recordId']

        st, body = reader_b.request('POST', '/reservations', {'bookId': book3})
        check('B reserve queue pos1', st, body, 201)
        res_b3 = body['data']['reservationId']
        assert body['data']['queuePosition'] == 1

        st, body = reader_c.request('POST', '/reservations', {'bookId': book3})
        check('C reserve queue pos2', st, body, 201)
        res_c3 = body['data']['reservationId']
        assert body['data']['queuePosition'] == 2

        st, body = get(reader_c, '/reservations/mine', {'status': 'WAITING', 'bookId': book3})
        check('C waiting queue position', st, body, 200)
        assert body['data']['items'][0]['queuePosition'] == 2

        st, body = reader_b.request('POST', '/reservations/%s/cancel' % res_b3)
        check('B cancel queue reservation', st, body, 200)
        st, body = reader_c.request('POST', '/reservations/%s/cancel' % res_c3)
        check('C cancel queue reservation', st, body, 200)
        st, body = reader_a.request('POST', '/borrows/%s/return' % rec_a3)
        check('A return queue book', st, body, 200)

        # 过期通知：到书后把取书期限改到过去，列表查询应自动取消
        st, body = reader_a.request('POST', '/borrows', {'bookId': book2})
        check('A borrow expiry book', st, body, 201)
        rec_a2 = body['data']['recordId']
        st, body = reader_b.request('POST', '/reservations', {'bookId': book2})
        check('B reserve expiry book', st, body, 201)
        res2 = body['data']['reservationId']
        st, body = reader_a.request('POST', '/borrows/%s/return' % rec_a2)
        check('A return expiry book', st, body, 200)
        st, body = get(reader_b, '/reservations/' + res2)
        check('expiry reservation notified', st, body, 200)
        assert body['data']['status'] == 'NOTIFIED'
        mysql('UPDATE reservations SET expire_date = DATE_SUB(NOW(), INTERVAL 1 DAY) WHERE reservation_id = %s' % res2)
        st, body = get(reader_b, '/reservations/mine', {'status': 'CANCELLED', 'bookId': book2})
        check('expired reservation auto cancelled', st, body, 200)
        assert body['data']['total'] == 1
        assert body['data']['items'][0]['reservationId'] == res2
        assert body['data']['items'][0]['status'] == 'CANCELLED'

        st, body = reader_b.request('POST', '/reservations/%s/cancel' % res2)
        check('cancel expired 409', st, body, 409, 'INVALID_STATUS')

        # 参数与边界
        st, body = reader_b.request('POST', '/reservations', {'bookId': 0})
        check('invalid bookId 400', st, body, 400, 'VALIDATION_ERROR')
        st, body = reader_b.request('POST', '/reservations', {'bookId': 999999})
        check('nonexistent book 404', st, body, 404, 'NOT_FOUND')
        st, body = get(reader_b, '/reservations/mine', {'size': 1000})
        check('mine size clamp', st, body, 200)
        assert body['data']['size'] == 100
        st, body = get(reader_b, '/reservations/mine', {'page': 9999})
        check('mine page empty', st, body, 200)
        assert body['data']['items'] == []

        print('M4 SMOKE OK')
    finally:
        try:
            accounts = ','.join([account_a, account_b, account_c])
            mysql('DELETE FROM fine_records WHERE account_id IN (%s)' % accounts)
            mysql('DELETE FROM reservations WHERE account_id IN (%s)' % accounts)
            mysql('DELETE FROM borrow_records WHERE account_id IN (%s)' % accounts)
            if created_books:
                mysql('DELETE FROM books WHERE book_id IN (%s)' % ','.join(created_books))
            print('cleanup ok')
        except Exception as exc:
            print('cleanup warning:', exc)


if __name__ == '__main__':
    main()