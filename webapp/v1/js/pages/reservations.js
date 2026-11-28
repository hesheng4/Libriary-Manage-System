(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var state = { page: 1, size: 10, records: [] };

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function statusBadge(record) {
        if (record.status === 'NOTIFIED') {
            return '<span class="badge badge-ok">已到书</span>';
        }
        if (record.status === 'COMPLETED') {
            return '<span class="badge badge-ok">已完成</span>';
        }
        if (record.status === 'CANCELLED') {
            return record.isExpired
                ? '<span class="badge badge-bad">已过期</span>'
                : '<span class="badge badge-bad">已取消</span>';
        }
        return '<span class="badge">排队中</span>';
    }

    function notificationCell(record) {
        if (record.status === 'NOTIFIED') {
            return '<span class="reservation-notice">' + CatalogUI.escapeHtml(record.notifyDate || '—')
                + '</span><span class="sub">请在 ' + CatalogUI.escapeHtml(record.expireDate || '—') + ' 前借阅</span>';
        }
        if (record.status === 'WAITING') {
            return '<span class="muted-cell">等待库存释放</span><span class="sub">到书后生成 3 天取书期</span>';
        }
        return '<span class="muted-cell">—</span>';
    }

    function queueCell(record) {
        if (record.status === 'WAITING' && record.queuePosition != null) {
            return '<span class="queue-pill">第 ' + Number(record.queuePosition) + ' 位</span>';
        }
        return '<span class="muted-cell">—</span>';
    }

    function renderRows(items) {
        state.records = items || [];
        if (!state.records.length) {
            $('reservation-rows').innerHTML = '';
            $('empty-state').hidden = false;
            return;
        }
        $('empty-state').hidden = true;
        var html = '';
        state.records.forEach(function (record) {
            var cancel = record.canCancel
                ? '<button class="btn btn-ghost btn-danger" type="button" data-cancel="' + CatalogUI.escapeHtml(record.reservationId) + '">取消预约</button>'
                : '';
            html += '<tr>'
                + '<td class="title-cell"><a class="title-link" href="book-detail.html?bookId=' + encodeURIComponent(record.bookId) + '">'
                + CatalogUI.escapeHtml(record.bookTitle || '未知图书') + '</a>'
                + '<span class="sub">预约 #' + CatalogUI.escapeHtml(record.reservationId) + ' · 图书 #' + CatalogUI.escapeHtml(record.bookId) + '</span></td>'
                + '<td class="date-cell">' + CatalogUI.escapeHtml(record.reservationDate || '—') + '</td>'
                + '<td class="date-cell">' + notificationCell(record) + '</td>'
                + '<td>' + queueCell(record) + '</td>'
                + '<td>' + statusBadge(record) + '</td>'
                + '<td class="ops">' + cancel
                + '<a class="btn btn-ghost" href="book-detail.html?bookId=' + encodeURIComponent(record.bookId) + '">图书</a></td>'
                + '</tr>';
        });
        $('reservation-rows').innerHTML = html;
    }

    function load() {
        var params = { status: $('status').value, page: state.page, size: state.size };
        $('reservation-rows').innerHTML = '<tr><td colspan="6" class="muted-cell">正在加载预约记录…</td></tr>';
        LibraryApi.get('/reservations/mine' + CatalogUI.queryString(params)).then(function (response) {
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

    function cancelReservation(reservationId) {
        var record = null;
        state.records.forEach(function (item) {
            if (String(item.reservationId) === String(reservationId)) record = item;
        });
        if (!window.confirm('确认取消《' + (record ? record.bookTitle : '该图书') + '》的预约吗？')) return;
        var button = document.querySelector('[data-cancel="' + reservationId + '"]');
        if (button) button.disabled = true;
        LibraryApi.post('/reservations/' + encodeURIComponent(reservationId) + '/cancel').then(function (response) {
            CatalogUI.showMessage($('page-message'), (response && response.message) || '取消预约成功', 'ok');
            load();
        }).catch(function (error) {
            CatalogUI.showMessage($('page-message'), errorText(error), 'error');
            if (button) button.disabled = false;
        });
    }

    $('filter-form').addEventListener('submit', function (event) {
        event.preventDefault();
        state.page = 1;
        load();
    });

    $('reservation-rows').addEventListener('click', function (event) {
        var reservationId = event.target.getAttribute('data-cancel');
        if (reservationId) cancelReservation(reservationId);
    });

    CatalogUI.initSession({ requireLogin: true, loginUrl: 'login.html', homeUrl: 'index.html', messageBox: 'page-message' })
        .then(function (user) {
            if (!user) return;
            load();
        });
})();