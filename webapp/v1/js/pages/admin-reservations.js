(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var state = { page: 1, size: 10 };

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function statusBadge(record) {
        if (record.status === 'NOTIFIED') return '<span class="badge badge-ok">已到书</span>';
        if (record.status === 'COMPLETED') return '<span class="badge badge-ok">已完成</span>';
        if (record.status === 'CANCELLED') return '<span class="badge badge-bad">已取消</span>';
        return '<span class="badge">排队中</span>';
    }

    function queueCell(record) {
        if (record.status === 'WAITING' && record.queuePosition != null) {
            return '<span class="queue-pill">第 ' + Number(record.queuePosition) + ' 位</span>';
        }
        return '<span class="muted-cell">—</span>';
    }

    function notificationCell(record) {
        if (!record.notifyDate && !record.expireDate) return '<span class="muted-cell">—</span>';
        var html = '<span class="reservation-notice">' + CatalogUI.escapeHtml(record.notifyDate || '—') + '</span>';
        if (record.expireDate) html += '<span class="sub">到期 ' + CatalogUI.escapeHtml(record.expireDate) + '</span>';
        return html;
    }

    function renderRows(items) {
        if (!items || !items.length) {
            $('reservation-rows').innerHTML = '';
            $('empty-state').hidden = false;
            return;
        }
        $('empty-state').hidden = true;
        var html = '';
        items.forEach(function (record) {
            html += '<tr>'
                + '<td><span class="record-id">#' + CatalogUI.escapeHtml(record.reservationId) + '</span></td>'
                + '<td class="account-cell">' + CatalogUI.escapeHtml(record.username || '未知读者')
                + '<span class="sub">' + CatalogUI.escapeHtml(record.accountId) + '</span></td>'
                + '<td class="title-cell"><a class="title-link" href="../book-detail.html?bookId=' + encodeURIComponent(record.bookId) + '">'
                + CatalogUI.escapeHtml(record.bookTitle || '未知图书') + '</a>'
                + '<span class="sub">图书 #' + CatalogUI.escapeHtml(record.bookId) + '</span></td>'
                + '<td class="date-cell">' + CatalogUI.escapeHtml(record.reservationDate || '—') + '</td>'
                + '<td class="date-cell">' + notificationCell(record) + '</td>'
                + '<td>' + statusBadge(record) + '</td>'
                + '<td>' + queueCell(record) + '</td>'
                + '</tr>';
        });
        $('reservation-rows').innerHTML = html;
    }

    function load() {
        var accountId = $('account-id').value.trim();
        if (accountId && !/^\d{12}$/.test(accountId)) {
            CatalogUI.showMessage($('page-message'), '读者账号必须是 12 位数字', 'error');
            return;
        }
        var params = { page: state.page, size: state.size };
        if (accountId) params.accountId = accountId;
        if ($('status').value !== 'ALL') params.status = $('status').value;
        $('reservation-rows').innerHTML = '<tr><td colspan="7" class="muted-cell">正在加载预约记录…</td></tr>';
        LibraryApi.get('/reservations' + CatalogUI.queryString(params)).then(function (response) {
            var data = (response && response.data) || { items: [], total: 0, page: 1, size: state.size, totalPages: 0 };
            state.page = Number(data.page || 1);
            renderRows(data.items || []);
            $('result-count').textContent = data.total == null ? 0 : data.total;
            CatalogUI.renderPagination($('pagination'), data, function (target) {
                state.page = target;
                load();
            });
        }).catch(function (error) {
            $('reservation-rows').innerHTML = '';
            CatalogUI.showMessage($('page-message'), '预约记录加载失败：' + errorText(error), 'error');
        });
    }

    $('filter-form').addEventListener('submit', function (event) {
        event.preventDefault();
        state.page = 1;
        load();
    });

    $('btn-reset').addEventListener('click', function () {
        $('filter-form').reset();
        state.page = 1;
        load();
    });

    CatalogUI.initSession({ requireAdmin: true, loginUrl: '../login.html', homeUrl: '../index.html', messageBox: 'page-message' })
        .then(function (user) {
            if (!user) return;
            load();
        });
})();