(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var currentUser = null;
    var currentBook = null;
    var activeBorrow = null;
    var activeReservation = null;

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function info(label, value) {
        return '<div><dt>' + label + '</dt><dd>' + (value == null || value === '' ? '—' : CatalogUI.escapeHtml(value)) + '</dd></div>';
    }

    function reservationLabel() {
        if (!activeReservation) return '';
        if (activeReservation.status === 'NOTIFIED') return '已通知 · 查看我的预约';
        return '已预约 · 查看我的预约';
    }

    function borrowActions(book) {
        var available = Number(book.availableCopies || 0);
        var actions = '<a class="btn btn-primary" href="books.html">返回书库</a>';
        if (!currentUser) {
            actions += '<a class="btn btn-ghost" href="login.html">登录后借阅或预约</a>';
            return actions;
        }

        if (activeBorrow) {
            actions += '<a class="btn btn-ghost" href="borrows.html">已借阅 · 查看我的借阅</a>';
        } else if (available > 0) {
            actions += '<button class="btn btn-ghost" type="button" data-borrow>借阅这本书</button>';
        } else {
            actions += '<button class="btn btn-ghost" type="button" disabled>暂无库存</button>';
        }

        if (!activeBorrow) {
            if (activeReservation) {
                actions += '<a class="btn btn-ghost" href="reservations.html">' + reservationLabel() + '</a>';
            } else if (available <= 0) {
                actions += '<button class="btn btn-ghost" type="button" data-reserve>预约这本书</button>';
            } else {
                actions += '<button class="btn btn-ghost" type="button" disabled title="有可借副本时无需预约">有库存可直接借阅</button>';
            }
        }
        return actions;
    }

    function render(book) {
        currentBook = book;
        var available = Number(book.availableCopies || 0);
        var total = Number(book.totalCopies || 0);
        var status;
        var statusClass;
        if (activeBorrow) {
            status = '已借阅 · 应还 ' + (activeBorrow.dueDate || '—');
            statusClass = 'badge badge-ok';
        } else if (activeReservation && activeReservation.status === 'NOTIFIED') {
            status = '预约到书 · 请在 ' + (activeReservation.expireDate || '3 天内') + ' 前借阅';
            statusClass = 'badge badge-pending';
        } else if (activeReservation) {
            status = activeReservation.queuePosition != null
                ? '已预约 · 排队第 ' + activeReservation.queuePosition + ' 位'
                : '已预约 · 等待库存释放';
            statusClass = 'badge';
        } else if (available > 0) {
            status = '可借 ' + available + ' 册';
            statusClass = 'badge badge-ok';
        } else {
            status = '暂时无可借册数';
            statusClass = 'badge badge-pending';
        }
        document.title = book.title + ' · 图书借阅管理系统';
        $('detail-card').innerHTML = ''
            + '<div class="detail-head">'
            + '  <div><p class="eyebrow">馆藏图书</p><h1>' + CatalogUI.escapeHtml(book.title) + '</h1>'
            + '  <p class="byline">' + CatalogUI.escapeHtml(book.author || '佚名') + ' · ' + CatalogUI.escapeHtml(book.publisher || '出版社未知') + '</p></div>'
            + '  <div><span class="' + statusClass + '">' + CatalogUI.escapeHtml(status) + '</span></div>'
            + '</div>'
            + '<div class="detail-stats four">'
            + '  <div class="detail-stat"><span>馆藏总册数</span><strong>' + total + '</strong></div>'
            + '  <div class="detail-stat"><span>当前可借</span><strong>' + available + '</strong></div>'
            + '  <div class="detail-stat"><span>历史借阅次数</span><strong>' + Number(book.borrowCount || 0) + '</strong></div>'
            + '  <div class="detail-stat"><span>当前在借</span><strong>' + Number(book.currentBorrowed || 0) + '</strong></div>'
            + '</div>'
            + '<dl class="detail-grid">'
            + info('图书编号', book.bookId)
            + info('分类', book.categoryName || '未分类')
            + info('ISBN', book.isbn)
            + info('出版社', book.publisher)
            + info('出版日期', book.publishDate)
            + info('入藏日期', book.addDate)
            + '</dl>'
            + '<div class="detail-actions">' + borrowActions(book) + '</div>'
            + '<p class="form-hint" style="margin-top:12px">借期 31 天，每本图书可续借 1 次；预约到书后 3 天内有效，逾期自动取消。</p>';
    }

    function showError(message) {
        $('detail-card').innerHTML = '<div class="empty-state"><strong>无法显示图书详情</strong><span>'
            + CatalogUI.escapeHtml(message) + '</span><p><a class="btn btn-primary" href="books.html">返回书库</a></p></div>';
    }

    function loadActiveBorrow() {
        if (!currentUser) return Promise.resolve(null);
        return LibraryApi.get('/borrows/mine' + CatalogUI.queryString({ status: 'ACTIVE', page: 1, size: 100 }))
            .then(function (response) {
                var items = (response && response.data && response.data.items) || [];
                activeBorrow = null;
                items.forEach(function (item) {
                    if (String(item.bookId) === String(currentBook.bookId)) activeBorrow = item;
                });
                return activeBorrow;
            })
            .catch(function () {
                activeBorrow = null;
                return null;
            });
    }

    function loadActiveReservation() {
        if (!currentUser) return Promise.resolve(null);
        return LibraryApi.get('/reservations/mine' + CatalogUI.queryString({
            status: 'ACTIVE', bookId: currentBook.bookId, page: 1, size: 100
        })).then(function (response) {
            var items = (response && response.data && response.data.items) || [];
            activeReservation = items.length ? items[0] : null;
            return activeReservation;
        }).catch(function () {
            activeReservation = null;
            return null;
        });
    }

    function reloadBook() {
        return LibraryApi.get('/books/' + encodeURIComponent(currentBook.bookId)).then(function (response) {
            currentBook = response.data;
            return currentBook;
        });
    }

    function refreshAll() {
        return Promise.all([reloadBook(), loadActiveBorrow(), loadActiveReservation()]).then(function () {
            render(currentBook);
        });
    }

    function borrowBook() {
        var button = document.querySelector('[data-borrow]');
        if (button) {
            button.disabled = true;
            button.textContent = '借阅中…';
        }
        LibraryApi.post('/borrows', { bookId: currentBook.bookId }).then(function (response) {
            activeBorrow = response && response.data;
            CatalogUI.showMessage($('page-message'), '借阅成功，应还日期 ' + (activeBorrow ? activeBorrow.dueDate : '—'), 'ok');
            return refreshAll();
        }).catch(function (error) {
            if (error.status === 401) {
                window.location.href = 'login.html';
                return;
            }
            CatalogUI.showMessage($('page-message'), errorText(error), 'error');
            if (error.body && error.body.error && error.body.error.code === 'ALREADY_BORROWED') {
                return Promise.all([loadActiveBorrow(), loadActiveReservation()]).then(function () { render(currentBook); });
            }
        }).finally(function () {
            var current = document.querySelector('[data-borrow]');
            if (current) {
                current.disabled = false;
                current.textContent = '借阅这本书';
            }
        });
    }

    function reserveBook() {
        var button = document.querySelector('[data-reserve]');
        if (button) {
            button.disabled = true;
            button.textContent = '预约中…';
        }
        LibraryApi.post('/reservations', { bookId: currentBook.bookId }).then(function (response) {
            activeReservation = response && response.data;
            var message = '预约成功';
            if (activeReservation && activeReservation.queuePosition != null) {
                message += '，当前排队第 ' + activeReservation.queuePosition + ' 位';
            }
            CatalogUI.showMessage($('page-message'), message, 'ok');
            return refreshAll();
        }).catch(function (error) {
            if (error.status === 401) {
                window.location.href = 'login.html';
                return;
            }
            CatalogUI.showMessage($('page-message'), errorText(error), 'error');
            var code = error.body && error.body.error ? error.body.error.code : '';
            if (code === 'ALREADY_RESERVED' || code === 'BOOK_AVAILABLE') {
                return refreshAll();
            }
        }).finally(function () {
            var current = document.querySelector('[data-reserve]');
            if (current) {
                current.disabled = false;
                current.textContent = '预约这本书';
            }
        });
    }

    $('detail-card').addEventListener('click', function (event) {
        if (event.target.getAttribute('data-borrow') != null) borrowBook();
        if (event.target.getAttribute('data-reserve') != null) reserveBook();
    });

    var bookId = CatalogUI.params().bookId;
    if (!bookId || !/^\d+$/.test(bookId)) {
        showError('缺少有效的图书编号');
        return;
    }

    Promise.all([
        CatalogUI.initSession({ loginUrl: 'login.html', homeUrl: 'index.html' }),
        LibraryApi.get('/books/' + encodeURIComponent(bookId)).then(function (response) { return response.data; })
    ]).then(function (results) {
        currentUser = results[0];
        currentBook = results[1];
        return Promise.all([loadActiveBorrow(), loadActiveReservation()]).then(function () {
            render(currentBook);
        });
    }).catch(function (error) {
        showError(error.status === 404 ? '图书不存在或已被下架' : errorText(error));
    });
})();