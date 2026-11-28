(function (global) {
    'use strict';

    function escapeHtml(value) {
        if (value == null) return '';
        return String(value)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function roleText(role) {
        if (role === 'ROOT') return 'root';
        if (role === 'ADMIN') return '管理员';
        return '读者';
    }

    function setUser(user) {
        var label = document.getElementById('current-user');
        var action = document.getElementById('auth-action');
        if (!label || !action) return;
        var loginUrl = global.__CATALOG_LOGIN_URL || (label.getAttribute('data-login-url') || 'login.html');
        var isAdmin = !!(user && (user.role === 'ADMIN' || user.role === 'ROOT'));
        document.querySelectorAll('[data-admin-only]').forEach(function (item) {
            item.hidden = !isAdmin;
        });
        if (user) {
            label.textContent = user.username + ' · ' + roleText(user.role);
            action.textContent = '退出';
            action.href = 'javascript:void(0)';
            action.onclick = function (event) {
                event.preventDefault();
                LibraryApi.post('/auth/logout').finally(function () {
                    global.location.href = loginUrl;
                });
            };
        } else {
            label.textContent = '访客 · 可浏览书库';
            action.textContent = '登录';
            action.href = loginUrl;
            action.onclick = null;
        }
    }

    function initSession(options) {
        options = options || {};
        global.__CATALOG_LOGIN_URL = options.loginUrl || (options.requireAdmin ? '../login.html' : 'login.html');
        return LibraryApi.get('/auth/me').then(function (response) {
            var user = response && response.data;
            if (!user) throw new Error('登录状态异常');
            if (options.requireAdmin && user.role !== 'ADMIN' && user.role !== 'ROOT') {
                global.location.href = options.homeUrl || '../index.html';
                return null;
            }
            setUser(user);
            return user;
        }).catch(function (error) {
            if (error.status === 401) {
                if (options.requireAdmin || options.requireLogin) {
                    global.location.href = (options.loginUrl || '../login.html')
                        + '?next=' + encodeURIComponent(global.location.href);
                    return null;
                }
                setUser(null);
                return null;
            }
            setUser(null);
            if (options.requireAdmin || options.requireLogin) {
                showMessage(options.messageBox, '会话检查失败：' + error.message, 'error');
            }
            return null;
        });
    }

    function showMessage(element, text, kind) {
        if (!element) return;
        element.textContent = text || '';
        element.className = 'inline-alert' + (text ? ' show ' + (kind || 'info') : '');
        if (text) {
            global.clearTimeout(element.__timer);
            element.__timer = global.setTimeout(function () {
                element.className = 'inline-alert';
                element.textContent = '';
            }, 4200);
        }
    }

    function paramsObject() {
        var result = {};
        var query = global.location.search.replace(/^\?/, '');
        if (!query) return result;
        query.split('&').forEach(function (pair) {
            if (!pair) return;
            var parts = pair.split('=');
            result[decodeURIComponent(parts[0])] = decodeURIComponent((parts[1] || '').replace(/\+/g, ' '));
        });
        return result;
    }

    function queryString(params) {
        var parts = [];
        Object.keys(params || {}).forEach(function (key) {
            var value = params[key];
            if (value === undefined || value === null || value === '') return;
            parts.push(encodeURIComponent(key) + '=' + encodeURIComponent(value));
        });
        return parts.length ? '?' + parts.join('&') : '';
    }

    function renderPagination(container, data, onGo) {
        if (!container) return;
        var page = Number(data.page || 1);
        var totalPages = Number(data.totalPages || 0);
        if (totalPages <= 1) {
            container.innerHTML = '';
            return;
        }
        var html = '<span class="page-info">第 ' + page + ' / ' + totalPages + ' 页</span>';
        html += '<button type="button" class="page-btn" data-page="' + (page - 1) + '" ' + (page <= 1 ? 'disabled' : '') + '>上一页</button>';
        var start = Math.max(1, page - 2);
        var end = Math.min(totalPages, start + 4);
        start = Math.max(1, end - 4);
        for (var i = start; i <= end; i++) {
            html += '<button type="button" class="page-btn ' + (i === page ? 'active' : '') + '" data-page="' + i + '">' + i + '</button>';
        }
        html += '<button type="button" class="page-btn" data-page="' + (page + 1) + '" ' + (page >= totalPages ? 'disabled' : '') + '>下一页</button>';
        container.innerHTML = html;
        container.querySelectorAll('[data-page]').forEach(function (button) {
            button.addEventListener('click', function () {
                if (button.disabled) return;
                var target = Number(button.getAttribute('data-page'));
                if (target >= 1 && target <= totalPages) onGo(target);
            });
        });
    }

    function openModal(id) {
        var modal = document.getElementById(id);
        if (modal) modal.classList.add('show');
    }

    function closeModal(id) {
        var modal = document.getElementById(id);
        if (modal) modal.classList.remove('show');
    }

    global.CatalogUI = {
        escapeHtml: escapeHtml,
        initSession: initSession,
        setUser: setUser,
        showMessage: showMessage,
        params: paramsObject,
        queryString: queryString,
        renderPagination: renderPagination,
        openModal: openModal,
        closeModal: closeModal
    };
})(window);
