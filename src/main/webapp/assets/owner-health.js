(function () {
  'use strict';

  const main = document.querySelector('main');
  if (!main || !window.PawCareAuth) return;
  const path = window.location.pathname;
  const marker = path.indexOf('/stitch/');
  const contextPath = marker >= 0 ? path.slice(0, marker) : '';

  function escapeHtml(value) {
    return String(value == null || value === '' ? 'Not recorded' : value)
      .replace(/[&<>"']/g, function (character) {
        return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[character];
      });
  }

  async function json(response) {
    let data;
    try { data = await response.json(); } catch (_) { data = null; }
    if (!response.ok) throw new Error(data && (data.message || data.error) || 'The request could not be completed.');
    return data;
  }

  function get(url) {
    return window.PawCareAuth.request(url, { method: 'GET', headers: { Accept: 'application/json' } }).then(json);
  }

  function renderShell() {
    main.innerHTML = '<div class="flex flex-col w-full px-margin pb-space-xl gap-space-lg">' +
      '<section class="flex flex-col gap-space-md pt-space-xs"><div><h1 class="font-headline-md text-headline-md text-on-surface tracking-tight">Health &amp; Medical Records</h1>' +
      '<p class="font-body-md text-body-md text-on-surface-variant">View the medical information recorded for your pets.</p></div>' +
      '<label class="font-label-md text-on-surface" for="health-animal-select">Choose a pet</label>' +
      '<select id="health-animal-select" class="w-full bg-surface-container-lowest text-on-surface p-3 rounded-lg shadow-sm"><option>Loading your pets…</option></select>' +
      '<p id="health-status" class="font-body-sm text-on-surface-variant" role="status"></p></section>' +
      '<section id="health-profile" class="hidden bg-surface-container-lowest rounded-lg p-space-lg shadow-sm"></section>' +
      '<section class="flex flex-col gap-space-md"><div class="flex items-center justify-between"><h2 class="font-title-lg text-title-lg text-on-surface font-bold">Vaccinations</h2><span id="vaccination-count" class="font-label-sm text-on-surface-variant"></span></div>' +
      '<div id="health-vaccinations" class="flex flex-col gap-space-sm" aria-live="polite"></div></section>' +
      '<section class="flex flex-col gap-space-md"><div class="flex items-center justify-between"><h2 class="font-title-lg text-title-lg text-on-surface font-bold">Treatments</h2><span id="treatment-count" class="font-label-sm text-on-surface-variant"></span></div>' +
      '<div id="health-treatments" class="flex flex-col gap-space-sm" aria-live="polite"></div></section>' +
      '<p class="font-body-sm text-on-surface-variant">Only the veterinarian authorized for your pet can add or change medical records.</p></div>';
  }

  function showMessage(message, isError) {
    const status = document.getElementById('health-status');
    status.textContent = message || '';
    status.classList.toggle('text-error', Boolean(isError));
    status.classList.toggle('text-on-surface-variant', !isError);
  }

  function renderRecord(record) {
    const details = Object.entries(record).filter(function (entry) {
      return entry[1] != null && entry[1] !== '' && !['id', 'medicalRecordId', 'veterinarianId', 'animalId'].includes(entry[0]);
    });
    return '<article class="bg-surface-container-lowest rounded-lg p-space-md shadow-sm"><dl class="grid grid-cols-1 sm:grid-cols-2 gap-3">' +
      details.map(function (entry) {
        const label = entry[0].replace(/([A-Z])/g, ' $1').replace(/^./, function (letter) { return letter.toUpperCase(); });
        return '<div><dt class="font-label-sm text-on-surface-variant">' + escapeHtml(label) + '</dt><dd class="font-body-md text-on-surface">' + escapeHtml(entry[1]) + '</dd></div>';
      }).join('') + '</dl></article>';
  }

  function renderList(target, countTarget, records, emptyText) {
    const panel = document.getElementById(target);
    document.getElementById(countTarget).textContent = records.length + (records.length === 1 ? ' record' : ' records');
    if (!records.length) {
      panel.innerHTML = '<div class="bg-surface-container-lowest rounded-lg p-space-lg text-center"><p class="font-body-sm text-on-surface-variant">' + emptyText + '</p></div>';
      return;
    }
    panel.innerHTML = records.map(renderRecord).join('');
  }

  async function loadPet(animal, select) {
    showMessage('Loading medical history…', false);
    const profile = document.getElementById('health-profile');
    profile.classList.add('hidden');
    document.getElementById('health-vaccinations').replaceChildren();
    document.getElementById('health-treatments').replaceChildren();
    try {
      const base = contextPath + '/api/animals/' + encodeURIComponent(animal.id);
      const results = await Promise.allSettled([
        get(base + '/medical-record'), get(base + '/vaccinations'), get(base + '/treatments')
      ]);
      const recordResult = results[0];
      if (recordResult.status === 'rejected') throw recordResult.reason;
      const record = recordResult.value;
      profile.innerHTML = '<div class="flex flex-col gap-3"><div class="flex items-center gap-3"><span class="w-12 h-12 rounded-full bg-surface-container-low text-primary flex items-center justify-center"><span translate="no" class="material-symbols-outlined">pets</span></span>' +
        '<div><h2 class="font-title-lg text-title-lg text-on-surface font-bold">' + escapeHtml(animal.name) + '</h2><p class="font-body-sm text-on-surface-variant">' + escapeHtml(animal.speciesCode) + ' • ' + escapeHtml(animal.breedCode) + '</p></div></div>' +
        '<dl class="grid grid-cols-1 sm:grid-cols-3 gap-3">' +
        '<div><dt class="font-label-sm text-on-surface-variant">Allergies</dt><dd class="font-body-md text-on-surface">' + escapeHtml(record.allergies) + '</dd></div>' +
        '<div><dt class="font-label-sm text-on-surface-variant">Chronic conditions</dt><dd class="font-body-md text-on-surface">' + escapeHtml(record.chronicConditions) + '</dd></div>' +
        '<div><dt class="font-label-sm text-on-surface-variant">Blood group</dt><dd class="font-body-md text-on-surface">' + escapeHtml(record.bloodGroup) + '</dd></div>' +
        '</dl><p class="font-label-sm text-on-surface-variant">Last updated: ' + escapeHtml(record.updatedAt) + '</p></div>';
      profile.classList.remove('hidden');
      if (results[1].status === 'fulfilled') {
        renderList('health-vaccinations', 'vaccination-count', results[1].value, 'No vaccination records have been added.');
      } else {
        document.getElementById('health-vaccinations').innerHTML = '<p class="font-body-sm text-error">' + escapeHtml(results[1].reason.message) + '</p>';
      }
      if (results[2].status === 'fulfilled') {
        renderList('health-treatments', 'treatment-count', results[2].value, 'No treatment records have been added.');
      } else {
        document.getElementById('health-treatments').innerHTML = '<p class="font-body-sm text-error">' + escapeHtml(results[2].reason.message) + '</p>';
      }
      showMessage('', false);
    } catch (error) {
      showMessage(error.message || 'Medical history could not be loaded.', true);
      renderList('health-vaccinations', 'vaccination-count', [], 'Could not load vaccination records.');
      renderList('health-treatments', 'treatment-count', [], 'Could not load treatment records.');
    }
  }

  async function start() {
    renderShell();
    const select = document.getElementById('health-animal-select');
    try {
      const animals = await get(contextPath + '/api/animals');
      if (!Array.isArray(animals)) throw new Error('The animal list response was invalid.');
      select.replaceChildren();
      if (!animals.length) {
        select.add(new Option('No pets registered', ''));
        showMessage('Add a pet before viewing medical history.', false);
        return;
      }
      animals.forEach(function (animal) { select.add(new Option(animal.name + ' — ' + animal.speciesCode, String(animal.id))); });
      select.addEventListener('change', function () {
        const animal = animals.find(function (item) { return String(item.id) === select.value; });
        if (animal) loadPet(animal, select);
      });
      const requestedId = new URLSearchParams(window.location.search).get('animalId');
      const selected = animals.find(function (item) { return String(item.id) === requestedId; }) || animals[0];
      select.value = String(selected.id);
      await loadPet(selected, select);
    } catch (error) {
      select.replaceChildren(new Option('Pet list unavailable', ''));
      showMessage(error.message || 'Your pets could not be loaded.', true);
    }
  }

  start();
})();
