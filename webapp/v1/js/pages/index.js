(function () {
    'use strict';

    var badge = document.getElementById('health-badge');
    var status = document.getElementById('health-status');
    var meta = document.getElementById('health-meta');
    var json = document.getElementById('health-json');
    var refresh = document.getElementById('refresh-health');
    var currentUser = document.getElementById('current-user');
    var welcomeTitle = document.getElementById('welcome-title');
    var logout = document.getElementById('logout');

    function setBadge(kind, text) {
        badge.className = 'badge ' + kind;
        badge.textContent = text;
    }

    function loadHealth() {
        setBadge('badge-pending', '检查中');
        status.textContent = '正在请求 /api/v1/health…';
        meta.textContent = '—';

        LibraryApi.get('/health').then(function (response) {
            if (!response || response.success !== true) {
                throw new Error((response && response.message) || '响应格式不正确');
            }
            var data = response.data || {};
            setBadge('badge-ok', '运行正常');
            status.textContent = 'API 正常 · ' + (data.status || 'UP');
            meta.textContent = (data.service || 'library-management') +
                ' · v' + (data.version || '0.1.0') +
                ' · ' + (data.timestamp || '');
            json.textContent = JSON.stringify(response, null, 2);
        }).catch(function (error) {
            setBadge('badge-bad', '不可用');
            status.textContent = '健康检查失败';
            meta.textContent = error.message;
            json.textContent = error.body ? JSON.stringify(error.body, null, 2) : error.message;
        });
    }

    function loadCurrentUser() {
        return LibraryApi.get('/auth/me').then(function (response) {
            if (!response || !response.success) throw new Error('未登录');
            var user = response.data || {};
            var role = user.role === 'ROOT' ? 'root' : user.role === 'ADMIN' ? '管理员' : '读者';
            currentUser.textContent = user.username + ' · ' + role;
            welcomeTitle.textContent = '你好，' + user.username;
            if (user.status === 'PENDING') {
                welcomeTitle.textContent += '（账号待授权）';
            }
        }).catch(function (error) {
            if (error.status === 401) {
                window.location.href = 'login.html';
                return;
            }
            currentUser.textContent = '会话检查失败';
        });
    }

    refresh.addEventListener('click', loadHealth);
    logout.addEventListener('click', function () {
        LibraryApi.post('/auth/logout').then(function () {
            window.location.href = 'login.html';
        }).catch(function () {
            window.location.href = 'login.html';
        });
    });

    loadHealth();
    loadCurrentUser();
})();
