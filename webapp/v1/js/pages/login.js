(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var currentResetTicket = null;

    function show(el, kind, text) {
        el.className = 'alert show alert-' + kind;
        el.textContent = text;
    }

    function hide(el) {
        el.className = 'alert';
        el.textContent = '';
    }

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function setBusy(button, busy, label) {
        button.disabled = busy;
        button.textContent = busy ? '请稍候…' : label;
    }

    function showPane(name) {
        $('login-pane').classList.toggle('hidden', name !== 'login');
        $('register-pane').classList.toggle('hidden', name !== 'register');
        $('forgot-pane').classList.toggle('hidden', name !== 'forgot');
        $('tab-login').classList.toggle('active', name === 'login');
        $('tab-register').classList.toggle('active', name === 'register');
    }

    function loadCaptcha() {
        var button = $('captcha-question');
        button.textContent = '加载中…';
        LibraryApi.get('/auth/captcha').then(function (response) {
            if (!response || !response.success) throw new Error('验证码加载失败');
            var data = response.data || {};
            $('captcha-id').value = data.captchaId || '';
            button.textContent = data.question || '点击刷新';
        }).catch(function (error) {
            button.textContent = '点击重试';
            show($('login-message'), 'error', errorText(error));
        });
    }

    $('captcha-question').addEventListener('click', loadCaptcha);

    $('tab-login').addEventListener('click', function () { showPane('login'); });
    $('tab-register').addEventListener('click', function () { showPane('register'); });
    $('forgot-link').addEventListener('click', function () {
        showPane('forgot');
        $('forgot-form').classList.remove('hidden');
        $('reset-form').classList.add('hidden');
        hide($('forgot-message'));
    });
    $('forgot-back').addEventListener('click', function () { showPane('login'); });

    $('login-form').addEventListener('submit', function (event) {
        event.preventDefault();
        hide($('login-message'));
        var accountId = $('login-account').value.trim();
        var password = $('login-password').value;
        var captchaAnswer = $('login-captcha').value.trim();
        if (!/^\d{12}$/.test(accountId)) {
            show($('login-message'), 'error', '请输入 12 位数字账号');
            return;
        }
        if (!password) {
            show($('login-message'), 'error', '请输入密码');
            return;
        }
        if (!captchaAnswer) {
            show($('login-message'), 'error', '请输入验证码');
            return;
        }

        var button = $('login-submit');
        setBusy(button, true, '登录');
        LibraryApi.post('/auth/login', {
            accountId: accountId,
            password: password,
            captchaId: $('captcha-id').value,
            captchaAnswer: captchaAnswer
        }).then(function (response) {
            if (!response || !response.success) throw new Error((response && response.message) || '登录失败');
            window.location.href = 'index.html';
        }).catch(function (error) {
            show($('login-message'), 'error', errorText(error));
            $('login-captcha').value = '';
            loadCaptcha();
        }).then(function () {
            setBusy(button, false, '登录');
        });
    });

    $('register-form').addEventListener('submit', function (event) {
        event.preventDefault();
        hide($('register-message'));
        var accountId = $('register-account').value.trim();
        var username = $('register-username').value.trim();
        var phone = $('register-phone').value.trim();
        var password = $('register-password').value;
        var confirm = $('register-confirm').value;

        if (!/^\d{12}$/.test(accountId)) {
            show($('register-message'), 'error', '账号必须是 12 位数字');
            return;
        }
        if (username.length < 2 || username.length > 50) {
            show($('register-message'), 'error', '用户名需为 2–50 个字符');
            return;
        }
        if (!/^\d{11}$/.test(phone)) {
            show($('register-message'), 'error', '请输入 11 位手机号');
            return;
        }
        if (password.length < 8) {
            show($('register-message'), 'error', '密码至少 8 位');
            return;
        }
        if (password !== confirm) {
            show($('register-message'), 'error', '两次输入的密码不一致');
            return;
        }

        var button = $('register-submit');
        setBusy(button, true, '注册');
        LibraryApi.post('/auth/register', {
            accountId: accountId,
            username: username,
            password: password,
            phone: phone
        }).then(function (response) {
            if (!response || !response.success) throw new Error((response && response.message) || '注册失败');
            show($('register-message'), 'ok', '注册成功，账号待 root 授权后可登录。');
            $('login-account').value = accountId;
            $('register-form').reset();
            setTimeout(function () { showPane('login'); }, 1600);
        }).catch(function (error) {
            show($('register-message'), 'error', errorText(error));
        }).then(function () {
            setBusy(button, false, '注册');
        });
    });

    $('forgot-form').addEventListener('submit', function (event) {
        event.preventDefault();
        hide($('forgot-message'));
        var accountId = $('forgot-account').value.trim();
        var username = $('forgot-username').value.trim();
        var phone = $('forgot-phone').value.trim();
        if (!/^\d{12}$/.test(accountId) || !username || !/^\d{11}$/.test(phone)) {
            show($('forgot-message'), 'error', '请填写正确的 12 位账号、用户名和 11 位手机号');
            return;
        }

        var button = $('forgot-submit');
        setBusy(button, true, '验证身份');
        LibraryApi.post('/auth/password/verify', {
            accountId: accountId,
            username: username,
            phone: phone
        }).then(function (response) {
            if (!response || !response.success) throw new Error((response && response.message) || '身份验证失败');
            currentResetTicket = response.data && response.data.resetTicket;
            if (!currentResetTicket) throw new Error('未获取到重置凭证');
            $('forgot-form').classList.add('hidden');
            $('reset-form').classList.remove('hidden');
            show($('forgot-message'), 'ok', '身份验证通过，请在 10 分钟内设置新密码。');
        }).catch(function (error) {
            show($('forgot-message'), 'error', errorText(error));
        }).then(function () {
            setBusy(button, false, '验证身份');
        });
    });

    $('reset-form').addEventListener('submit', function (event) {
        event.preventDefault();
        hide($('forgot-message'));
        var password = $('reset-password').value;
        var confirm = $('reset-confirm').value;
        if (password.length < 8) {
            show($('forgot-message'), 'error', '新密码至少 8 位');
            return;
        }
        if (password !== confirm) {
            show($('forgot-message'), 'error', '两次输入的新密码不一致');
            return;
        }
        if (!currentResetTicket) {
            show($('forgot-message'), 'error', '重置凭证已失效，请重新验证身份');
            return;
        }

        var button = $('reset-submit');
        setBusy(button, true, '重置密码');
        LibraryApi.post('/auth/password/reset', {
            resetTicket: currentResetTicket,
            newPassword: password
        }).then(function () {
            currentResetTicket = null;
            $('reset-form').reset();
            $('reset-form').classList.add('hidden');
            $('forgot-form').classList.remove('hidden');
            show($('forgot-message'), 'ok', '密码已重置，请使用新密码登录。');
        }).catch(function (error) {
            show($('forgot-message'), 'error', errorText(error));
        }).then(function () {
            setBusy(button, false, '重置密码');
        });
    });

    loadCaptcha();
    LibraryApi.get('/auth/me').then(function (response) {
        if (response && response.success) window.location.href = 'index.html';
    }).catch(function () { /* 未登录时停留在此页 */ });
})();
