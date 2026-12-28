// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

// The dashboard works without this file; it only adds conveniences.
(function () {
  "use strict";

  var root = document.documentElement;
  var isEn = root.lang === "en";

  // Keep language toggle redirecting back to the exact current path and query string.
  document.querySelectorAll("input[data-lang-next]").forEach(function (input) {
    var current = location.pathname + location.search;
    input.value = current;
    if (input.form) {
      input.form.addEventListener("submit", function () {
        input.value = location.pathname + location.search;
      });
    }
  });

  function isDark() {
    var set = root.getAttribute("data-theme");
    if (set) return set === "dark";
    return window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches;
  }

  // The theme switch: the server reads the cookie, so the next page loads in the same theme.
  document.querySelectorAll("[data-theme-toggle]").forEach(function (button) {
    button.hidden = false;
    button.addEventListener("click", function () {
      var next = isDark() ? "light" : "dark";
      root.setAttribute("data-theme", next);
      document.cookie = "ett_theme=" + next + "; path=/admin; max-age=31536000; SameSite=Lax";
    });
  });

  // A select that applies its form as soon as it changes, such as rows per page. Listened for
  // on the document, so selects swapped in by the week view below work too.
  document.addEventListener("change", function (event) {
    var select = event.target;
    if (select.matches && select.matches("select[data-autosubmit]")) select.form.submit();
  });

  // The week view of Gestionare orar: a class, an empty hour or "Închide" swaps the grid and
  // its panel instead of loading the page again. The links stay plain links, so the address,
  // Back and a new tab still work, and any failure falls back to loading the page.
  if (document.querySelector(".wg-layout") && window.fetch && window.history.pushState) {
    document.addEventListener("click", function (event) {
      if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey ||
          event.shiftKey || event.altKey) return;
      var link = event.target.closest && event.target.closest(
        ".wg-layout a.wg-block, .wg-layout a.wg-new, .wg-panel .head a"
      );
      if (!link || link.origin !== location.origin) return;
      event.preventDefault();
      swapWeek(link.href, true);
    });
    window.addEventListener("popstate", function () { swapWeek(location.href, false); });
  }

  var weekRequest = 0;
  function swapWeek(url, push) {
    var mine = ++weekRequest;
    fetch(url, { credentials: "same-origin" })
      .then(function (response) {
        // a signed-out session ends on the sign-in page, which is not a week
        if (!response.ok || response.url.indexOf("/schedule") < 0) throw new Error("not the week");
        return response.text();
      })
      .then(function (html) {
        if (mine !== weekRequest) return;
        var next = new DOMParser().parseFromString(html, "text/html").querySelector(".wg-layout");
        var current = document.querySelector(".wg-layout");
        if (!next || !current) throw new Error("not the week");
        var scroller = current.querySelector(".wg-scroll");
        var left = scroller ? scroller.scrollLeft : 0;
        // main's children fade in on load; a swapped-in week should not, or it looks like a reload
        next.style.animation = "none";
        current.replaceWith(next);
        var nextScroller = next.querySelector(".wg-scroll");
        if (nextScroller) nextScroller.scrollLeft = left;
        if (push) history.pushState(null, "", url);
        var panel = next.querySelector(".wg-panel");
        if (panel) {
          // on a phone the panel sits above the grid, so bring it into view
          if (panel.getBoundingClientRect().top < 0 || panel.getBoundingClientRect().top > window.innerHeight) {
            panel.scrollIntoView({ block: "start" });
          }
          var first = panel.querySelector("select, input:not([type=hidden])");
          if (first) first.focus({ preventScroll: true });
        }
      })
      .catch(function () { location.href = url; });
  }

  // "Select all on this page", and how many rows are ticked.
  document.querySelectorAll("input[data-select-all]").forEach(function (all) {
    var boxes = Array.prototype.slice.call(
      document.querySelectorAll('input[type=checkbox][name="' + all.getAttribute("data-select-all") + '"]')
    );
    var counts = document.querySelectorAll("[data-selected-count]");
    function update() {
      var ticked = boxes.filter(function (box) { return box.checked; }).length;
      all.checked = ticked > 0 && ticked === boxes.length;
      all.indeterminate = ticked > 0 && ticked < boxes.length;
      counts.forEach(function (count) {
        if (ticked === 0) count.textContent = "";
        else if (isEn) count.textContent = ticked + " selected";
        else count.textContent = ticked === 1 ? "1 selectată" : ticked + " selectate";
      });
    }
    all.hidden = false;
    all.addEventListener("change", function () {
      boxes.forEach(function (box) { box.checked = all.checked; });
      update();
    });
    boxes.forEach(function (box) { box.addEventListener("change", update); });
    update();
  });
  // The compose pages: the phone beside the form follows what is typed. Without this file the
  // "Previzualizează" button draws the same preview on the server.
  var phone = document.querySelector("[data-phone-preview]");
  var compose = document.querySelector("form[data-compose]");
  if (phone && compose) livePreview(compose);

  function livePreview(form) {
    var DAYS = isEn
      ? ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"]
      : ["Duminică", "Luni", "Marți", "Miercuri", "Joi", "Vineri", "Sâmbătă"];
    var MONTHS = isEn
      ? ["January", "February", "March", "April", "May", "June", "July", "August",
        "September", "October", "November", "December"]
      : ["ianuarie", "februarie", "martie", "aprilie", "mai", "iunie", "iulie", "august",
        "septembrie", "octombrie", "noiembrie", "decembrie"];

    function each(selector, action) {
      Array.prototype.forEach.call(document.querySelectorAll(selector), action);
    }
    function value(name) {
      var field = form.elements[name];
      if (!field) return "";
      if (field.type === "checkbox") return field.checked ? "on" : "";
      return field.value.trim();
    }
    function show(element, text) {
      var blank = !text;
      element.textContent = blank ? element.getAttribute("data-empty") || "" : text;
      element.classList.toggle("is-empty", blank);
    }

    // "Joi, 20 noiembrie, 10:00 - 12:00 · Aula BN", as whenAndWhere in EventRoutes.kt writes it
    function day(text) {
      var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(text);
      if (!m) return null;
      var date = new Date(+m[1], +m[2] - 1, +m[3]);
      return DAYS[date.getDay()] + ", " + date.getDate() + " " + MONTHS[date.getMonth()];
    }
    function when(withPlace) {
      var start = day(value("start_date"));
      var from = value("start_time").slice(0, 5);
      if (!start || !from) return "";
      var to = value("end_time").slice(0, 5);
      var endDay = value("end_date") && value("end_date") !== value("start_date") ? day(value("end_date")) : null;
      var line = start + ", " + from;
      if (to) line += endDay ? " - " + endDay + ", " + to : " - " + to;
      var place = value("place");
      return withPlace && place ? line + " · " + place : line;
    }

    var MAX_GALLERY = 8;
    var pendingGallery = [];
    var galleryLimitWarning = "";

    function syncPendingInput() {
      var gFile = form.elements.gallery_upload;
      if (!gFile || typeof DataTransfer !== "function") return;
      var dt = new DataTransfer();
      pendingGallery.forEach(function (entry) { dt.items.add(entry.file); });
      gFile.files = dt.files;
    }

    function stagedGalleryItems() {
      var list = form.querySelector("[data-gallery-list]");
      return list ? Array.prototype.slice.call(list.querySelectorAll(".gallery-item")) : [];
    }

    function renderPendingGallery() {
      var pendingEl = form.querySelector("[data-gallery-pending]");
      if (!pendingEl) return;
      pendingEl.innerHTML = "";
      pendingGallery.forEach(function (entry, idx) {
        var row = document.createElement("div");
        row.className = "gallery-item is-pending";

        var img = document.createElement("img");
        img.src = entry.url;
        img.alt = entry.file.name;
        row.appendChild(img);

        var meta = document.createElement("div");
        meta.className = "gallery-meta";

        var name = document.createElement("div");
        name.className = "gallery-file-name";
        var kb = Math.max(1, Math.round(entry.file.size / 1024));
        name.textContent = entry.file.name + " (" + kb + " KB)";
        meta.appendChild(name);

        var btns = document.createElement("div");
        btns.className = "gallery-btns";
        var rm = document.createElement("button");
        rm.type = "button";
        rm.className = "danger small";
        rm.setAttribute("data-pending-remove", String(idx));
        rm.textContent = isEn ? "Remove" : "Elimină";
        btns.appendChild(rm);
        meta.appendChild(btns);

        row.appendChild(meta);
        pendingEl.appendChild(row);
      });
      pendingEl.hidden = pendingGallery.length === 0;
    }

    function syncGalleryUi() {
      var items = stagedGalleryItems();
      items.forEach(function (item, idx) {
        var up = item.querySelector("[data-gallery-up]");
        if (up) up.hidden = idx === 0;
      });
      renderPendingGallery();
      var total = items.length + pendingGallery.length;
      each("[data-gallery-count]", function (badge) {
        badge.textContent = String(total);
        badge.hidden = total === 0;
      });
      each("[data-gallery-limit]", function (msg) {
        msg.textContent = galleryLimitWarning;
        msg.hidden = !galleryLimitWarning;
      });
    }

    function syncToggles() {
      each("[data-toggle-group]", function (group) {
        var name = group.getAttribute("data-toggle-group");
        var cb = form.elements[name];
        group.hidden = !(cb && cb.checked);
      });
    }

    function setRowFieldId(row, inputSelector, newId) {
      var input = row.querySelector(inputSelector);
      if (!input) return;
      var oldId = input.id;
      if (oldId && oldId !== newId) {
        var lbl = row.querySelector('label[for="' + oldId + '"]');
        if (lbl) lbl.setAttribute("for", newId);
      }
      input.id = newId;
    }

    function reindexRichRows() {
      each("[data-button-row]", function (row, idx) {
        setRowFieldId(row, 'input[name="button_label"]', "btn-label-" + idx);
        setRowFieldId(row, 'input[name="button_url"]', "btn-url-" + idx);
        var cb = row.querySelector('input[name="button_primary"]');
        if (cb) cb.value = String(idx);
      });
      each("[data-poll-opt-row]", function (row, idx) {
        var inp = row.querySelector('input[name="poll_option_label"]');
        if (inp) {
          var lbl = (isEn ? "Option " : "Varianta ") + (idx + 1);
          inp.placeholder = lbl;
          inp.setAttribute("aria-label", lbl);
        }
      });
      each("[data-form-field-row]", function (row, idx) {
        setRowFieldId(row, 'input[name="form_field_label"]', "ff-label-" + idx);
        setRowFieldId(row, 'select[name="form_field_kind"]', "ff-kind-" + idx);
        setRowFieldId(row, 'textarea[name="form_field_options"]', "ff-opts-" + idx);
        var cb = row.querySelector('input[name="form_field_required"]');
        if (cb) cb.value = String(idx);
      });
    }

    function updateRichPreview() {
      each("[data-preview-gallery]", function (container) {
        container.innerHTML = "";
        var srcs = [];
        each("[data-gallery-list] .gallery-item img", function (img) {
          if (img.getAttribute("src")) srcs.push({ src: img.getAttribute("src"), alt: img.alt || "" });
        });
        pendingGallery.forEach(function (entry) { srcs.push({ src: entry.url, alt: entry.file.name }); });
        srcs.slice(0, MAX_GALLERY).forEach(function (item) {
          var el = document.createElement("img");
          el.src = item.src;
          el.alt = item.alt;
          container.appendChild(el);
        });
        container.hidden = srcs.length === 0;
      });

      each("[data-preview-buttons]", function (container) {
        container.innerHTML = "";
        var count = 0;
        each("[data-button-row]", function (row) {
          var labelInp = row.querySelector('input[name="button_label"]');
          var priCb = row.querySelector('input[name="button_primary"]');
          var label = labelInp ? labelInp.value.trim() : "";
          if (!label) return;
          var span = document.createElement("span");
          span.className = priCb && priCb.checked ? "p-btn primary" : "p-btn";
          span.textContent = label;
          container.appendChild(span);
          count++;
        });
        container.hidden = count === 0;
      });

      each("[data-preview-poll]", function (container) {
        var on = !!value("poll_enabled");
        container.hidden = !on;
        if (!on) return;
        container.innerHTML = "";
        var title = document.createElement("strong");
        title.textContent = value("poll_question") || (isEn ? "Poll question" : "Întrebarea sondajului");
        container.appendChild(title);
        var labels = [];
        each('[data-poll-opt-row] input[name="poll_option_label"]', function (inp) {
          var t = inp.value.trim();
          if (t) labels.push(t);
        });
        if (!labels.length) labels = isEn ? ["Option 1", "Option 2"] : ["Varianta 1", "Varianta 2"];
        labels.forEach(function (t) {
          var opt = document.createElement("div");
          opt.className = "p-opt";
          opt.textContent = t;
          container.appendChild(opt);
        });
      });

      each("[data-preview-form]", function (container) {
        var on = !!value("form_enabled");
        container.hidden = !on;
        if (!on) return;
        container.innerHTML = "";
        var title = document.createElement("strong");
        title.textContent = value("form_title") || (isEn ? "Form" : "Formular");
        container.appendChild(title);
        var labels = [];
        each('[data-form-field-row] input[name="form_field_label"]', function (inp) {
          var t = inp.value.trim();
          if (t) labels.push(t);
        });
        if (!labels.length) labels = [isEn ? "Question" : "Întrebare"];
        labels.forEach(function (t) {
          var wrap = document.createElement("div");
          wrap.className = "p-field";
          wrap.textContent = t;
          var box = document.createElement("div");
          box.className = "p-input";
          wrap.appendChild(box);
          container.appendChild(wrap);
        });
      });
    }

    function fields() {
      syncToggles();
      each("[data-preview-text]", function (el) { show(el, value(el.getAttribute("data-preview-text"))); });
      each("[data-preview-when]", function (el) { show(el, when(el.getAttribute("data-preview-when") === "full")); });
      each("[data-preview-show]", function (el) { el.hidden = !value(el.getAttribute("data-preview-show")); });
      each("[data-preview-hide]", function (el) { el.hidden = !!value(el.getAttribute("data-preview-hide")); });
      each("[data-count]", function (el) {
        var field = form.elements[el.getAttribute("data-count")];
        if (field) el.textContent = field.value.length + " / " + el.getAttribute("data-max");
      });
      syncGalleryUi();
      updateRichPreview();
    }

    // The list item shows the text without its marks, cut as markdownPreview cuts it.
    function excerpt(html) {
      var holder = document.createElement("div");
      holder.innerHTML = html;
      var parts = [];
      Array.prototype.forEach.call(holder.children, function (block) {
        if (block.tagName === "UL") {
          Array.prototype.forEach.call(block.children, function (item) { parts.push(item.textContent); });
        } else {
          parts.push(block.textContent);
        }
      });
      var text = parts.join(" ").replace(/\s+/g, " ").trim();
      if (text.length <= 240) return text;
      var cut = text.charCodeAt(239) >= 0xD800 && text.charCodeAt(239) <= 0xDBFF ? 239 : 240;
      return text.slice(0, cut).trim() + "...";
    }

    var timer = null;
    var latest = 0;
    function markdown() {
      var body = form.elements.body;
      if (!body) return;
      clearTimeout(timer);
      timer = setTimeout(function () {
        var mine = ++latest;
        var request = new XMLHttpRequest();
        request.open("POST", "/admin/preview/markdown");
        request.setRequestHeader("Content-Type", "application/x-www-form-urlencoded");
        request.onload = function () {
          // a signed-out session ends on the sign-in page; that is not a preview
          if (mine !== latest || request.status !== 200) return;
          if (request.responseURL && request.responseURL.indexOf("/admin/preview/markdown") < 0) return;
          var html = request.responseText;
          var blank = !body.value.trim();
          each("[data-preview-markdown]", function (el) {
            el.innerHTML = html;
            el.hidden = blank;
          });
          each("[data-preview-plain]", function (el) { show(el, excerpt(html)); });
        };
        request.send("text=" + encodeURIComponent(body.value));
      }, 300);
    }

    // The hero's shape follows the picture: square for a photo, up to 3:4 for a poster.
    each("[data-preview-hero] img", function (img) {
      img.addEventListener("load", function () {
        if (!img.naturalWidth || !img.naturalHeight) return;
        var ratio = Math.min(1, Math.max(0.75, img.naturalWidth / img.naturalHeight));
        img.parentNode.style.aspectRatio = String(ratio);
      });
    });

    var file = form.elements.image;
    var shown = null;
    if (file && window.URL && URL.createObjectURL) {
      file.addEventListener("change", function () {
        var chosen = file.files && file.files[0];
        if (!chosen) return;
        if (shown) URL.revokeObjectURL(shown);
        shown = URL.createObjectURL(chosen);
        each("img[data-preview-image]", function (img) {
          img.src = shown;
          img.hidden = false;
        });
        each("[data-preview-image-empty]", function (el) { el.hidden = true; });
      });
    }

    var galleryInput = form.elements.gallery_upload;
    if (galleryInput) {
      galleryInput.addEventListener("change", function () {
        var chosen = galleryInput.files ? Array.prototype.slice.call(galleryInput.files) : [];
        var canUseDataTransfer = typeof DataTransfer === "function";
        if (!canUseDataTransfer) {
          pendingGallery.forEach(function (entry) { URL.revokeObjectURL(entry.url); });
          pendingGallery = [];
        }
        galleryLimitWarning = "";
        var stagedCount = stagedGalleryItems().length;
        var seen = {};
        pendingGallery.forEach(function (entry) { seen[entry.key] = true; });
        var skippedForLimit = 0;
        chosen.forEach(function (f) {
          var key = f.name + ":" + f.size + ":" + f.lastModified;
          if (seen[key]) return;
          if (stagedCount + pendingGallery.length >= MAX_GALLERY) {
            skippedForLimit++;
            return;
          }
          seen[key] = true;
          var url = window.URL && URL.createObjectURL ? URL.createObjectURL(f) : "";
          pendingGallery.push({ file: f, url: url, key: key });
        });
        if (skippedForLimit > 0) {
          galleryLimitWarning = isEn
            ? "You can attach up to 8 images in total; extra files were ignored."
            : "Poți atașa cel mult 8 imagini în total; fișierele în plus nu au fost adăugate.";
        }
        syncPendingInput();
        fields();
      });
    }

    window.addEventListener("pagehide", function () {
      if (shown) URL.revokeObjectURL(shown);
      pendingGallery.forEach(function (entry) {
        if (entry.url) URL.revokeObjectURL(entry.url);
      });
    });

    var mdToolbar = form.querySelector("[data-md-toolbar]");
    if (mdToolbar && form.elements.body) {
      mdToolbar.hidden = false;
      mdToolbar.addEventListener("click", function (event) {
        var btn = event.target.closest("button[data-md]");
        if (!btn) return;
        var kind = btn.getAttribute("data-md");
        var ta = form.elements.body;
        var start = ta.selectionStart || 0;
        var end = ta.selectionEnd || 0;
        var sel = ta.value.slice(start, end);
        var insert = "";
        if (kind === "bold") insert = "**" + (sel || "text") + "**";
        else if (kind === "italic") insert = "*" + (sel || "text") + "*";
        else if (kind === "list") {
          var items = (sel || (isEn ? "item" : "element")).split("\n");
          insert = (start > 0 && ta.value.charAt(start - 1) !== "\n" ? "\n" : "") +
            items.map(function (line) { return line.trim() ? "- " + line : line; }).join("\n");
        }
        else if (kind === "link") insert = "[" + (sel || "link") + "](https://faima.upb.ro)";
        ta.focus();
        // insertText keeps Ctrl+Z working, setRangeText empties the undo history
        if (!document.execCommand("insertText", false, insert)) ta.setRangeText(insert, start, end, "end");
        fields();
        markdown();
      });
    }

    function appendClonedRow(listSelector, rowSelector, maxCount, resetRow) {
      var list = form.querySelector(listSelector);
      if (!list) return;
      var rows = list.querySelectorAll(rowSelector);
      if (rows.length >= maxCount || !rows.length) return;
      var clone = rows[0].cloneNode(true);
      resetRow(clone);
      list.appendChild(clone);
      reindexRichRows();
      fields();
    }

    form.addEventListener("click", function (event) {
      var addBtn = event.target.closest("[data-add-button]");
      if (addBtn) {
        event.preventDefault();
        appendClonedRow("[data-buttons-list]", "[data-button-row]", 5, function (row) {
          row.querySelectorAll('input[type="text"], input[type="url"]').forEach(function (i) { i.value = ""; });
          row.querySelectorAll('input[type="checkbox"]').forEach(function (i) { i.checked = false; });
        });
        return;
      }
      var addOpt = event.target.closest("[data-add-poll-option]");
      if (addOpt) {
        event.preventDefault();
        appendClonedRow("[data-poll-options]", "[data-poll-opt-row]", 10, function (row) {
          row.querySelectorAll("input").forEach(function (i) { i.value = ""; });
        });
        return;
      }
      var addField = event.target.closest("[data-add-form-field]");
      if (addField) {
        event.preventDefault();
        appendClonedRow("[data-form-fields]", "[data-form-field-row]", 15, function (row) {
          row.querySelectorAll('input[type="hidden"], input[type="text"], textarea').forEach(function (i) { i.value = ""; });
          row.querySelectorAll("select").forEach(function (s) { s.selectedIndex = 0; });
          row.querySelectorAll('input[type="checkbox"]').forEach(function (c) { c.checked = false; });
        });
        return;
      }
      var galleryUpBtn = event.target.closest("[data-gallery-up]");
      if (galleryUpBtn) {
        event.preventDefault();
        var item = galleryUpBtn.closest(".gallery-item");
        var prev = item && item.previousElementSibling;
        if (item && prev && prev.parentNode) {
          prev.parentNode.insertBefore(item, prev);
          fields();
        }
        return;
      }
      var galleryRemoveBtn = event.target.closest("[data-gallery-remove]");
      if (galleryRemoveBtn) {
        event.preventDefault();
        var rmItem = galleryRemoveBtn.closest(".gallery-item");
        if (rmItem) {
          rmItem.remove();
          galleryLimitWarning = "";
          fields();
        }
        return;
      }
      var pendingRemoveBtn = event.target.closest("[data-pending-remove]");
      if (pendingRemoveBtn) {
        event.preventDefault();
        var idx = parseInt(pendingRemoveBtn.getAttribute("data-pending-remove"), 10);
        if (!isNaN(idx) && idx >= 0 && idx < pendingGallery.length) {
          var removed = pendingGallery.splice(idx, 1)[0];
          if (removed && removed.url) URL.revokeObjectURL(removed.url);
          galleryLimitWarning = "";
          syncPendingInput();
          fields();
        }
        return;
      }
      var removeBtn = event.target.closest("[data-remove-row]");
      if (removeBtn) {
        var type = removeBtn.getAttribute("data-remove-row");
        var cfg = type === "button"
          ? { list: "[data-buttons-list]", row: "[data-button-row]", min: 1 }
          : type === "poll-opt"
            ? { list: "[data-poll-options]", row: "[data-poll-opt-row]", min: 2 }
            : type === "form-field"
              ? { list: "[data-form-fields]", row: "[data-form-field-row]", min: 1 }
              : null;
        if (!cfg) return;
        event.preventDefault();
        var list = form.querySelector(cfg.list);
        var row = removeBtn.closest(cfg.row);
        if (!list || !row) return;
        var all = list.querySelectorAll(cfg.row);
        if (all.length > cfg.min) {
          row.remove();
        } else if (type === "button") {
          row.querySelectorAll('input[type="text"], input[type="url"]').forEach(function (i) { i.value = ""; });
          row.querySelectorAll('input[type="checkbox"]').forEach(function (c) { c.checked = false; });
        }
        reindexRichRows();
        fields();
      }
    });

    form.addEventListener("input", function (event) {
      fields();
      if (event.target.name === "body") markdown();
    });
    form.addEventListener("change", fields);
    reindexRichRows();
    fields();
    guardText(form);

    // The phone starts in the dashboard's theme, also when that follows the system.
    if (isDark()) {
      var dark = phone.querySelector("[data-phone-tone=dark]");
      if (dark) dark.checked = true;
    }
  }

  // Nothing written on a compose page is lost or published twice: leaving asks first, a second
  // press waits for the first, and a form is only sent while the person is still signed in.
  function guardText(form) {
    var unsaved = form.getAttribute("data-compose") === "unsaved";
    var state = "idle"; // idle, asking the server, ready to send, sent
    function edited() { unsaved = true; }
    form.addEventListener("input", edited);
    form.addEventListener("change", edited);
    form.addEventListener("click", function (event) {
      if (event.target.closest("[data-md], [data-remove-row], [data-gallery-up], [data-gallery-remove], [data-pending-remove]")) edited();
    });
    window.addEventListener("beforeunload", function (event) {
      if (unsaved && state !== "sent") event.preventDefault();
    });
    window.addEventListener("pageshow", function () { state = "idle"; });

    var problem = document.createElement("p");
    problem.className = "notice error";
    problem.setAttribute("role", "alert");
    problem.hidden = true;
    form.querySelector(".compose-actions").before(problem);
    function stop(text, link) {
      state = "idle";
      problem.textContent = text;
      if (link) {
        var a = document.createElement("a");
        a.href = "/admin/login";
        a.target = "_blank";
        a.textContent = link;
        problem.append(" ", a);
      }
      problem.hidden = false;
      problem.scrollIntoView({ block: "nearest" });
    }

    form.addEventListener("submit", function (event) {
      if (state === "ready" || !form.requestSubmit) { state = "sent"; return; }
      event.preventDefault();
      if (state !== "idle") return;
      var button = event.submitter;
      if (!button || !button.name) {
        var lost = Array.prototype.filter.call(form.querySelectorAll("[data-answered]"), function (box) { return !box.checked; });
        if (!lost.every(function (box) { return confirm(box.getAttribute("data-answered")); })) return;
      }
      state = "asking";
      problem.hidden = true;
      fetch("/admin/preview/markdown", { method: "POST", body: new URLSearchParams({ text: "" }), redirect: "manual" })
        .then(function (response) {
          // the answer to a signed-out person is the sign-in page
          if (response.type === "opaqueredirect") {
            return isEn
              ? stop("Your session ended. Your text is still here: sign in in a new tab, then come back and press again.", "Sign in")
              : stop("Sesiunea s-a încheiat. Textul tău e încă aici: conectează-te într-o filă nouă, apoi revino și apasă din nou.", "Conectează-te");
          }
          state = "ready";
          form.requestSubmit(button);
          if (state === "ready") state = "idle"; // the browser found an invalid field
        })
        .catch(function () {
          stop(isEn
            ? "The server does not answer. Your text is still here: try again in a moment."
            : "Serverul nu răspunde. Textul tău e încă aici: încearcă din nou peste puțin timp.");
        });
    });
  }

  // Show/hide password toggle on every password input.
  var EYE_OPEN = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6-10-6-10-6z"/><circle cx="12" cy="12" r="2.8"/></svg>';
  var EYE_OFF = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 3l18 18"/><path d="M10.6 6.2A10.6 10.6 0 0 1 12 6c6.5 0 10 6 10 6a17.6 17.6 0 0 1-4.3 4.8"/><path d="M6.6 6.6C4 8.3 2 12 2 12s3.5 6 10 6c1.5 0 2.9-.3 4.2-.8"/><path d="M9.9 9.9a3 3 0 0 0 4.2 4.2"/></svg>';
  var showPwLabel = isEn ? "Show password" : "Arată parola";
  var hidePwLabel = isEn ? "Hide password" : "Ascunde parola";

  document.querySelectorAll('input[type="password"]').forEach(function (input) {
    if (input.closest(".pw-wrap")) return;
    var wrap = document.createElement("span");
    wrap.className = "pw-wrap";
    input.parentNode.insertBefore(wrap, input);
    wrap.appendChild(input);

    var btn = document.createElement("button");
    btn.type = "button";
    btn.className = "pw-toggle";
    btn.setAttribute("aria-pressed", "false");
    btn.setAttribute("aria-label", showPwLabel);
    btn.title = showPwLabel;
    btn.innerHTML = EYE_OPEN;
    wrap.appendChild(btn);

    btn.addEventListener("click", function () {
      var reveal = input.type === "password";
      input.type = reveal ? "text" : "password";
      btn.setAttribute("aria-pressed", reveal ? "true" : "false");
      var label = reveal ? hidePwLabel : showPwLabel;
      btn.setAttribute("aria-label", label);
      btn.title = label;
      btn.innerHTML = reveal ? EYE_OFF : EYE_OPEN;
    });

    if (input.form) {
      input.form.addEventListener("submit", function () {
        input.type = "password";
        btn.setAttribute("aria-pressed", "false");
        btn.setAttribute("aria-label", showPwLabel);
        btn.title = showPwLabel;
        btn.innerHTML = EYE_OPEN;
      });
    }
  });
})();
