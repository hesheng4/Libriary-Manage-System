(function (global) {
    'use strict';

    var defaultBase = new URL('../api/v1/', document.baseURI).toString().replace(/\/$/, '');

    function apiBase() {
        return (global.LIBRARY_API_BASE || defaultBase).replace(/\/$/, '');
    }

    function request(path, options) {
        options = options || {};
        var url = apiBase() + (path.charAt(0) === '/' ? path : '/' + path);
        var headers = Object.assign({ Accept: 'application/json' }, options.headers || {});
        if (options.body && !headers['Content-Type']) {
            headers['Content-Type'] = 'application/json';
        }
        var init = Object.assign({}, options, {
            headers: headers,
            credentials: 'same-origin'
        });

        return fetch(url, init).then(function (response) {
            return response.text().then(function (text) {
                var body = null;
                if (text) {
                    try {
                        body = JSON.parse(text);
                    } catch (e) {
                        body = { success: false, message: text };
                    }
                }
                if (!response.ok) {
                    var error = new Error((body && body.message) || ('请求失败（HTTP ' + response.status + '）'));
                    error.status = response.status;
                    error.body = body;
                    throw error;
                }
                return body;
            });
        });
    }

    function jsonBody(data) {
        return data == null ? undefined : JSON.stringify(data);
    }

    global.LibraryApi = {
        request: request,
        get: function (path) {
            return request(path);
        },
        post: function (path, data) {
            return request(path, { method: 'POST', body: jsonBody(data) });
        },
        put: function (path, data) {
            return request(path, { method: 'PUT', body: jsonBody(data) });
        },
        patch: function (path, data) {
            return request(path, { method: 'PATCH', body: jsonBody(data) });
        },
        del: function (path) {
            return request(path, { method: 'DELETE' });
        }
    };
})(window);
