#!/usr/bin/env python3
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
    print('%-32s %s%s' % (label, st, (' code=' + code) if code else ''))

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
    public = Client()
    st, body = get(public, '/books', {'page': 1, 'size': 2, 'sort': 'title'})
    check('public books page', st, body, 200)
    data = body['data']
    assert data['page'] == 1 and data['size'] == 2
    assert data['total'] >= 2 and len(data['items']) <= 2
    assert data['totalPages'] >= 1

    st, body = get(public, '/books', {'page': 999, 'size': 2})
    check('public books out of range', st, body, 200)
    assert body['data']['items'] == []

    st, body = get(public, '/books', {'size': 1000})
    check('public books size clamp', st, body, 200)
    assert body['data']['size'] == 100

    st, body = get(public, '/books/search', {'title': '__no_such_m2_book__', 'page': 1, 'size': 10})
    check('search empty result', st, body, 200)
    assert body['data']['total'] == 0 and body['data']['items'] == []

    st, body = get(public, '/books/search', {'author': '孔子', 'page': 1, 'size': 5})
    check('search by author', st, body, 200)
    assert body['data']['total'] >= 1
    for item in body['data']['items']:
        assert '孔子' in (item.get('author') or '')

    st, body = get(public, '/books/999999')
    check('book detail 404', st, body, 404, 'NOT_FOUND')

    st, body = get(public, '/categories', {'tree': 'true'})
    check('category tree', st, body, 200)
    assert isinstance(body['data'], list)

    st, body = get(public, '/categories/999999')
    check('category 404', st, body, 404, 'NOT_FOUND')

    stamp = str(int(time.time() * 1000))
    account = '8' + stamp[-11:]
    username = 'M2读者' + stamp[-4:]
    phone = '138' + stamp[-8:]
    password = 'reader1234'
    reader = Client()
    st, body = reader.request('POST', '/auth/register', {
        'accountId': account, 'username': username, 'password': password, 'phone': phone
    })
    check('reader register', st, body, 201)
    assert body['data']['user']['status'] == 'PENDING'

    admin = Client()
    st, body = login(admin, '100000000000', 'admin123')
    check('root login', st, body, 200)
    assert st == 200 and body['data']['user']['role'] == 'ROOT'

    st, body = admin.request('POST', '/authorization/authorize', {'targetId': int(account)}, OLD)
    check('authorize reader', st, body, 200)

    st, body = login(reader, account, password)
    check('reader login', st, body, 200)
    assert body['data']['user']['role'] == 'READER'

    st, body = reader.request('POST', '/books', {'title': 'ReaderBook', 'totalCopies': 1})
    check('reader create book forbidden', st, body, 403, 'FORBIDDEN')

    st, body = reader.request('DELETE', '/categories/1')
    check('reader delete category forbidden', st, body, 403, 'FORBIDDEN')

    cat1_name = 'M2测试分类' + stamp
    cat2_name = 'M2测试子类' + stamp
    st, body = admin.request('POST', '/categories', {'categoryName': cat1_name, 'description': 'M2 冒烟一级分类'})
    check('create category L1', st, body, 201)
    cat1 = body['data']['categoryId']
    assert body['data']['level'] == 1

    st, body = admin.request('POST', '/categories', {'categoryName': cat2_name, 'parentId': cat1})
    check('create category L2', st, body, 201)
    cat2 = body['data']['categoryId']
    assert body['data']['level'] == 2 and body['data']['parentId'] == cat1

    st, body = admin.request('POST', '/categories', {'categoryName': cat1_name})
    check('duplicate category 409', st, body, 409, 'CATEGORY_EXISTS')

    st, body = admin.request('POST', '/categories', {'categoryName': cat1_name + '孙', 'parentId': cat2})
    check('third level 400', st, body, 400, 'VALIDATION_ERROR')

    st, body = admin.request('DELETE', '/categories/' + cat1)
    check('delete category with child 409', st, body, 409, 'CATEGORY_IN_USE')

    book_a_payload = {
        'title': 'M2测试图书A' + stamp, 'author': '测试作者', 'isbn': 'M2A-' + stamp,
        'categoryId': cat2, 'totalCopies': 2, 'publisher': '测试出版社', 'publishDate': '2024-01-01'
    }
    st, body = admin.request('POST', '/books', book_a_payload)
    check('create book A', st, body, 201)
    book_a = body['data']['bookId']
    assert body['data']['totalCopies'] == 2 and body['data']['availableCopies'] == 2
    assert body['data']['categoryId'] == cat2

    st, body = admin.request('POST', '/books', dict(book_a_payload, title='重复ISBN图书'))
    check('duplicate isbn 409', st, body, 409, 'ISBN_EXISTS')

    st, body = admin.request('PATCH', '/books/' + book_a, {'totalCopies': 5, 'availableCopies': 99})
    check('update total copies up', st, body, 200)
    assert body['data']['totalCopies'] == 5 and body['data']['availableCopies'] == 5

    st, body = admin.request('PATCH', '/books/' + book_a, {'totalCopies': 1})
    check('update total copies down', st, body, 200)
    assert body['data']['totalCopies'] == 1 and body['data']['availableCopies'] == 1

    st, body = get(public, '/books/' + book_a)
    check('book A detail', st, body, 200)
    assert body['data']['borrowCount'] == 0 and body['data']['currentBorrowed'] == 0

    st, body = get(public, '/books/search', {'title': book_a_payload['title'], 'isbn': book_a_payload['isbn']})
    check('search by title+isbn', st, body, 200)
    assert body['data']['total'] == 1

    book_b_payload = {
        'title': 'M2测试图书B' + stamp, 'author': '借阅测试', 'isbn': 'M2B-' + stamp,
        'categoryId': cat2, 'totalCopies': 1
    }
    st, body = admin.request('POST', '/books', book_b_payload)
    check('create book B', st, body, 201)
    book_b = body['data']['bookId']

    sql = ("INSERT INTO borrow_records (account_id, book_id, borrow_date, due_date, status) "
           "VALUES (%s, %s, CURDATE(), DATE_ADD(CURDATE(), INTERVAL 30 DAY), '借阅中'); SELECT LAST_INSERT_ID();" % (account, book_b))
    record_id = mysql(sql).splitlines()[-1]
    mysql('UPDATE books SET available_copies = 0 WHERE book_id = %s' % book_b)
    print('%-32s %s' % ('inserted borrow record', record_id))

    st, body = get(public, '/books/' + book_b)
    check('book B borrowed detail', st, body, 200)
    assert body['data']['borrowCount'] == 1 and body['data']['currentBorrowed'] == 1
    assert body['data']['availableCopies'] == 0

    st, body = admin.request('PATCH', '/books/' + book_b, {'totalCopies': 0})
    check('total below borrowed 409', st, body, 409, 'COPIES_CONFLICT')

    st, body = admin.request('DELETE', '/books/' + book_b)
    check('delete borrowed book 409', st, body, 409, 'BOOK_IN_USE')

    st, body = admin.request('DELETE', '/categories/' + cat2)
    check('delete category with book 409', st, body, 409, 'CATEGORY_IN_USE')

    st, body = admin.request('DELETE', '/books/' + book_a)
    check('delete book A', st, body, 204)

    mysql('DELETE FROM borrow_records WHERE record_id = %s' % record_id)
    st, body = admin.request('DELETE', '/books/' + book_b)
    check('delete book B after records', st, body, 204)

    st, body = admin.request('DELETE', '/categories/' + cat2)
    check('delete category L2', st, body, 204)

    st, body = admin.request('DELETE', '/categories/' + cat1)
    check('delete category L1', st, body, 204)

    st, body = get(public, '/books/' + book_a)
    check('deleted book 404', st, body, 404, 'NOT_FOUND')
    print('M2 SMOKE OK')

if __name__ == '__main__':
    main()