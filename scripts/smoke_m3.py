#!/usr/bin/env python3
"""M3 借阅接口冒烟测试。"""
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
    print('%-34s %s%s' % (label, st, (' code=' + code) if code else ''))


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


def main():
    stamp = str(int(time.time() * 1000))
    account = '7' + stamp[-11:]
    username = 'M3读者' + stamp[-4:]
    phone = '139' + stamp[-8:]
    password = 'reader1234'
    created_books = []
    reader = Client()
    admin = Client()

    try:
        st, body = get(reader, '/borrows/mine')
        check('anonymous mine 401', st, body, 401, 'UNAUTHORIZED')

        st, body = reader.request('POST', '/auth/register', {
            'accountId': account, 'username': username, 'password': password, 'phone': phone
        })
        check('reader register', st, body, 201)
        assert body['data']['user']['status'] == 'PENDING'

        st, body = login(admin, '100000000000', 'admin123')
        check('root login', st, body, 200)
        assert body['data']['user']['role'] == 'ROOT'

        st, body = admin.request('POST', '/authorization/authorize', {'targetId': int(account)}, OLD)
        check('authorize reader', st, body, 200)

        st, body = login(reader, account, password)
        check('reader login', st, body, 200)
        assert body['data']['user']['role'] == 'READER'

        st, body = get(reader, '/borrows/mine')
        check('mine empty', st, body, 200)
        assert body['data']['total'] == 0 and body['data']['items'] == []

        book_a_payload = {
            'title': 'M3测试图书A' + stamp, 'author': '借阅作者', 'isbn': 'M3A-' + stamp,
            'totalCopies': 2, 'publisher': '测试出版社'
        }
        st, body = admin.request('POST', '/books', book_a_payload)
        check('create book A', st, body, 201)
        book_a = body['data']['bookId']
        created_books.append(book_a)
        assert body['data']['availableCopies'] == 2

        book_b_payload = {
            'title': 'M3测试图书B' + stamp, 'author': '借阅作者', 'isbn': 'M3B-' + stamp,
            'totalCopies': 2
        }
        st, body = admin.request('POST', '/books', book_b_payload)
        check('create book B', st, body, 201)
        book_b = body['data']['bookId']
        created_books.append(book_b)

        st, body = reader.request('POST', '/borrows', {'bookId': book_a})
        check('borrow book A', st, body, 201)
        rec_a = body['data']['recordId']
        assert body['data']['status'] == 'BORROWED'
        assert body['data']['fineAmount'] == '0.00' and body['data']['canReturn'] is True
        borrow_date = datetime.date.fromisoformat(body['data']['borrowDate'])
        due_date = datetime.date.fromisoformat(body['data']['dueDate'])
        assert (due_date - borrow_date).days == 31

        st, body = get(reader, '/books/' + book_a)
        check('book A stock after borrow', st, body, 200)
        assert body['data']['availableCopies'] == 1 and body['data']['currentBorrowed'] == 1

        st, body = reader.request('POST', '/borrows', {'bookId': book_a})
        check('duplicate borrow 409', st, body, 409, 'ALREADY_BORROWED')

        st, body = get(reader, '/borrows/mine', {'status': 'ACTIVE'})
        check('mine active', st, body, 200)
        assert body['data']['total'] == 1 and body['data']['items'][0]['recordId'] == rec_a

        st, body = get(reader, '/borrows/' + rec_a)
        check('own borrow detail', st, body, 200)
        assert body['data']['recordId'] == rec_a

        st, body = get(reader, '/borrows/999999')
        check('borrow detail 404', st, body, 404, 'NOT_FOUND')

        st, body = reader.request('POST', '/borrows/%s/renew' % rec_a)
        check('renew first time', st, body, 200)
        assert body['data']['renewCount'] == 1 and body['data']['canRenew'] is False
        due_date2 = datetime.date.fromisoformat(body['data']['dueDate'])
        assert (due_date2 - due_date).days == 31

        st, body = reader.request('POST', '/borrows/%s/renew' % rec_a)
        check('renew twice 409', st, body, 409, 'RENEW_LIMIT')

        st, body = reader.request('POST', '/borrows/%s/return' % rec_a)
        check('return book A', st, body, 200)
        assert body['data']['status'] == 'RETURNED' and body['data']['canReturn'] is False
        assert body['data']['fineAmount'] == '0.00'

        st, body = reader.request('POST', '/borrows/%s/return' % rec_a)
        check('return twice 409', st, body, 409, 'INVALID_STATUS')

        st, body = get(reader, '/books/' + book_a)
        check('book A stock after return', st, body, 200)
        assert body['data']['availableCopies'] == 2 and body['data']['currentBorrowed'] == 0

        st, body = reader.request('POST', '/borrows', {'bookId': book_a})
        check('reborrow book A', st, body, 201)
        rec_a2 = body['data']['recordId']

        st, body = get(reader, '/borrows')
        check('reader admin list 403', st, body, 403, 'FORBIDDEN')

        st, body = get(admin, '/borrows', {'accountId': account, 'status': 'ACTIVE', 'page': 1, 'size': 10})
        check('admin filter account active', st, body, 200)
        assert body['data']['total'] >= 1
        assert all(item['accountId'] == account for item in body['data']['items'])

        st, body = admin.request('POST', '/borrows/%s/return' % rec_a2)
        check('admin return reader record', st, body, 200)
        assert body['data']['status'] == 'RETURNED'

        st, body = admin.request('POST', '/borrows/%s/renew' % rec_a2)
        check('admin cannot renew other record', st, body, 403, 'FORBIDDEN')

        book_c_payload = {
            'title': 'M3逾期测试' + stamp, 'author': '逾期作者', 'isbn': 'M3C-' + stamp,
            'totalCopies': 1
        }
        st, body = admin.request('POST', '/books', book_c_payload)
        check('create book C', st, body, 201)
        book_c = body['data']['bookId']
        created_books.append(book_c)

        st, body = reader.request('POST', '/borrows', {'bookId': book_c})
        check('borrow book C', st, body, 201)
        rec_c = body['data']['recordId']
        mysql('UPDATE borrow_records SET due_date = DATE_SUB(CURDATE(), INTERVAL 1 DAY) WHERE record_id = %s' % rec_c)

        st, body = get(reader, '/borrows/mine', {'status': 'ACTIVE'})
        check('mine overdue flag', st, body, 200)
        item_c = next(item for item in body['data']['items'] if item['recordId'] == rec_c)
        assert item_c['isOverdue'] is True and item_c['canRenew'] is False

        st, body = get(admin, '/borrows', {'overdue': 'true', 'page': 1, 'size': 20})
        check('admin overdue filter', st, body, 200)
        assert any(item['recordId'] == rec_c for item in body['data']['items'])

        st, body = reader.request('POST', '/borrows/%s/renew' % rec_c)
        check('overdue renew 409', st, body, 409, 'OVERDUE')

        st, body = reader.request('POST', '/borrows/%s/return' % rec_c)
        check('overdue return creates fine', st, body, 200)
        assert body['data']['fineAmount'] == '0.10'
        assert body['data']['status'] == 'RETURNED'
        # 逾期罚款会阻止后续借阅，先清理这条未缴罚款
        mysql('DELETE FROM fine_records WHERE account_id = %s' % account)

        mysql('UPDATE users SET borrow_limit = 1 WHERE account_id = %s' % account)
        st, body = reader.request('POST', '/borrows', {'bookId': book_b})
        check('borrow book B with limit 1', st, body, 201)
        rec_b = body['data']['recordId']

        book_d_payload = {
            'title': 'M3上限测试' + stamp, 'author': '上限作者', 'isbn': 'M3D-' + stamp,
            'totalCopies': 1
        }
        st, body = admin.request('POST', '/books', book_d_payload)
        check('create book D', st, body, 201)
        book_d = body['data']['bookId']
        created_books.append(book_d)

        st, body = reader.request('POST', '/borrows', {'bookId': book_d})
        check('borrow limit 409', st, body, 409, 'BORROW_LIMIT')

        st, body = reader.request('POST', '/borrows/%s/return' % rec_b)
        check('return book B', st, body, 200)
        mysql('UPDATE users SET borrow_limit = 5 WHERE account_id = %s' % account)

        st, body = admin.request('PATCH', '/books/' + book_b, {'totalCopies': 0})
        check('set book B unavailable', st, body, 200)
        assert body['data']['availableCopies'] == 0

        st, body = reader.request('POST', '/borrows', {'bookId': book_b})
        check('book unavailable 409', st, body, 409, 'BOOK_UNAVAILABLE')

        st, body = admin.request('PATCH', '/books/' + book_b, {'totalCopies': 2})
        check('restore book B stock', st, body, 200)

        st, body = admin.request('POST', '/users/%s/blacklist' % account, {'reason': 'M3冒烟黑名单'})
        check('blacklist reader', st, body, 200)

        st, body = reader.request('POST', '/borrows', {'bookId': book_b})
        check('blacklisted borrow 409', st, body, 409, 'BLACKLISTED')

        st, body = admin.request('DELETE', '/users/%s/blacklist' % account)
        check('unblacklist reader', st, body, 200)

        st, body = reader.request('POST', '/borrows', {'bookId': book_b})
        check('borrow book B after unblacklist', st, body, 201)
        rec_b2 = body['data']['recordId']

        st, body = reader.request('POST', '/borrows', {'bookId': 999999})
        check('nonexistent book 404', st, body, 404, 'NOT_FOUND')

        st, body = reader.request('POST', '/borrows', {'bookId': 0})
        check('invalid bookId 400', st, body, 400, 'VALIDATION_ERROR')

        st, body = get(reader, '/borrows/mine', {'size': 1000})
        check('mine size clamp', st, body, 200)
        assert body['data']['size'] == 100

        st, body = reader.request('POST', '/borrows/%s/return' % rec_b2)
        check('final return book B', st, body, 200)

        print('M3 SMOKE OK')
    finally:
        try:
            mysql('DELETE FROM fine_records WHERE account_id = %s' % account)
            mysql('DELETE FROM borrow_records WHERE account_id = %s' % account)
            if created_books:
                mysql('DELETE FROM books WHERE book_id IN (%s)' % ','.join(created_books))
            mysql('UPDATE users SET borrow_limit = 5, is_blacklisted = 0 WHERE account_id = %s' % account)
            print('cleanup ok')
        except Exception as exc:
            print('cleanup warning:', exc)


if __name__ == '__main__':
    main()
