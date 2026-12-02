(function () {
  'use strict';

  const grid = document.getElementById('listingGrid');
  if (!grid) return;
  const status = document.createElement('p');
  status.className = 'font-body-md text-body-md text-on-surface-variant';
  status.setAttribute('role', 'status');
  grid.replaceChildren(status);

  const simulationBanner = document.querySelector('main > div > div:first-child');
  if (simulationBanner && simulationBanner.textContent.includes('DEMO SIMULATION')) simulationBanner.remove();
  document.querySelectorAll('span').forEach(function (node) {
    if (node.textContent.includes('18 Active Cases')) node.textContent = 'Approved community reports';
  });
  document.querySelectorAll('[onclick^="triggerSimulatedContact"]').forEach(function (button) { button.hidden = true; });

  const reportGrid = document.getElementById('viewReportContainer');
  const sampleDate = reportGrid?.querySelector('input[type="datetime-local"]');
  if (sampleDate) sampleDate.value = '';
  const samplePhone = reportGrid?.querySelector('input[type="tel"]');
  if (samplePhone) samplePhone.value = '';
  const sampleName = reportGrid?.querySelector('input[value*="Eleanor"]');
  if (sampleName) sampleName.value = '';
  const sampleEmail = reportGrid?.querySelector('input[type="email"]');
  if (sampleEmail) sampleEmail.value = '';
  const breedControl = document.getElementById('inputBreed');
  const dropzone = document.getElementById('dropzoneBox');
  const fileInput = document.createElement('input');
  fileInput.type = 'file';
  fileInput.accept = 'image/jpeg,image/png';
  fileInput.hidden = true;
  fileInput.addEventListener('click', function (event) { event.stopPropagation(); });
  dropzone?.appendChild(fileInput);
  if (breedControl && breedControl.tagName !== 'SELECT') {
    const breedSelect = document.createElement('select');
    breedSelect.id = 'inputBreed';
    breedSelect.required = true;
    breedSelect.className = breedControl.className;
    breedSelect.setAttribute('aria-label', 'Breed from PawCare catalog');
    breedSelect.innerHTML = '<option value="">Choose a breed</option>';
    breedControl.replaceWith(breedSelect);
  }
  const breedSelect = document.getElementById('inputBreed');
  const speciesButtons = document.querySelector('.species-btn')?.parentElement;
  const otherSpecies = document.createElement('select');
  otherSpecies.id = 'otherSpeciesCode';
  otherSpecies.className = 'hidden w-full px-space-md py-2.5 rounded-DEFAULT bg-surface-container-low text-on-surface font-body-md';
  otherSpecies.setAttribute('aria-label', 'Choose other species');
  if (speciesButtons) speciesButtons.insertAdjacentElement('afterend', otherSpecies);
  let species = [];
  let selectedSpeciesCode = 'CAT';
  let currentReportType = 'lost';
  async function loadBreeds(code) {
    selectedSpeciesCode = code;
    if (!breedSelect) return;
    breedSelect.innerHTML = '<option value="">Loading breeds…</option>';
    try {
      const response = await fetch(contextPath() + '/api/catalog/species/' + encodeURIComponent(code) + '/breeds', { headers: { Accept: 'application/json' } });
      if (!response.ok) throw new Error('Could not load the breed catalog.');
      const breeds = await response.json();
      breedSelect.innerHTML = '<option value="">Choose a breed</option>' + breeds.map(function (breed) {
        return '<option value="' + escapeHtml(breed.code) + '">' + escapeHtml(breed.name) + '</option>';
      }).join('');
    } catch (error) {
      breedSelect.innerHTML = '<option value="">Breed catalog unavailable</option>';
      showReportMessage(error.message, true);
    }
  }
  fetch(contextPath() + '/api/catalog/species', { headers: { Accept: 'application/json' } }).then(function (response) {
    if (!response.ok) throw new Error('Could not load the species catalog.');
    return response.json();
  }).then(function (rows) {
    species = rows;
    otherSpecies.innerHTML = rows.filter(function (row) { return row.code !== 'CAT' && row.code !== 'DOG'; }).map(function (row) {
      return '<option value="' + escapeHtml(row.code) + '">' + escapeHtml(row.name) + '</option>';
    }).join('');
    otherSpecies.addEventListener('change', function () { loadBreeds(otherSpecies.value); });
    if (species.length && species.some(function (row) { return row.code === 'CAT'; })) loadBreeds('CAT');
  }).catch(function (error) { showReportMessage(error.message, true); });

  const originalSetSpecies = window.setSpecies;
  window.setSpecies = function (choice, button) {
    if (typeof originalSetSpecies === 'function') originalSetSpecies(choice, button);
    if (choice === 'other') {
      otherSpecies.classList.remove('hidden');
      if (otherSpecies.value) loadBreeds(otherSpecies.value);
    } else {
      otherSpecies.classList.add('hidden');
      loadBreeds(choice === 'dog' ? 'DOG' : 'CAT');
    }
  };
  const originalSelectReportType = window.selectReportType;
  window.selectReportType = function (type) {
    if (typeof originalSelectReportType === 'function') originalSelectReportType(type);
    currentReportType = type === 'found' ? 'found' : 'lost';
  };

  function showReportMessage(text, error) {
    let notice = document.getElementById('reportSubmissionNotice');
    if (!notice) {
      notice = document.createElement('p');
      notice.id = 'reportSubmissionNotice';
      const form = document.getElementById('viewReportContainer');
      if (form) form.prepend(notice);
    }
    notice.className = error ? 'text-error font-body-md' : 'text-primary font-body-md';
    notice.setAttribute('role', error ? 'alert' : 'status');
    notice.textContent = text;
  }

  window.simulateUpload = function () { fileInput.click(); };
  fileInput.addEventListener('change', function () {
    const file = fileInput.files && fileInput.files[0];
    const preview = document.getElementById('uploadPreviewIndicator');
    if (!file || !preview) return;
    preview.querySelector('span:last-child').textContent = file.name + ' (' + Math.ceil(file.size / 1024) + ' KB)';
    preview.classList.remove('hidden');
    preview.classList.add('inline-flex');
  });
  window.submitSimulationForm = async function () {
    const petName = document.getElementById('inputPetName')?.value.trim() || '';
    const breedCode = breedSelect?.value || '';
    const color = document.getElementById('inputCoatColor')?.value.trim() || '';
    const markings = document.getElementById('inputMarkings')?.value.trim() || '';
    const dateValue = reportGrid?.querySelector('input[type="datetime-local"]')?.value || '';
    const area = reportGrid?.querySelector('select:not(#inputBreed):not(#otherSpeciesCode)')?.value || '';
    const street = reportGrid?.querySelector('input[placeholder*="corner of Elmwood"]')?.value.trim() || '';
    const notes = reportGrid?.querySelectorAll('textarea')[1]?.value.trim() || '';
    const phone = reportGrid?.querySelector('input[type="tel"]')?.value.trim() || '';
    const photo = fileInput.files && fileInput.files[0];
    const description = [color && 'Coat: ' + color, markings && 'Distinctive features: ' + markings, notes].filter(Boolean).join('\n');
    const location = [area, street].filter(Boolean).join(' — ');
    if (!breedCode || !dateValue || !location || !phone || !description || (currentReportType !== 'found' && !petName) || !photo) {
      showReportMessage('Complete the required fields and attach a JPEG or PNG photo before submitting.', true);
      return;
    }
    if (!/^image\/(jpeg|png)$/.test(photo.type) || photo.size > 5 * 1024 * 1024) {
      showReportMessage('Choose a JPEG or PNG image no larger than 5 MB.', true);
      return;
    }
    const button = reportGrid.querySelector('button[onclick="submitSimulationForm()"]');
    if (button) { button.disabled = true; button.dataset.originalText = button.textContent; button.textContent = 'Submitting report…'; }
    const form = new FormData();
    form.append('reportType', currentReportType === 'found' ? 'FOUND' : 'LOST');
    form.append('animalName', petName);
    form.append('speciesCode', selectedSpeciesCode);
    form.append('breedCode', breedCode);
    form.append('description', description);
    form.append('eventDate', dateValue.slice(0, 10));
    form.append('location', location);
    form.append('contactPhone', phone);
    form.append('photo', photo, photo.name);
    try {
      const response = await window.PawCareAuth.request('/api/lost-found', { method: 'POST', body: form, headers: { Accept: 'application/json' } });
      const body = await response.json().catch(function () { return {}; });
      if (!response.ok) throw new Error(body.message || body.detail || 'The report was not submitted.');
      showReportMessage('Report #' + body.id + ' was submitted and is pending administrator review.', false);
      await loadReports();
    } catch (error) {
      showReportMessage(error.message || 'The report was not submitted.', true);
    } finally {
      if (button) { button.disabled = false; button.textContent = button.dataset.originalText || 'Publish Community Alert'; }
    }
  };

  const staleCopy = Array.from(document.querySelectorAll('p, li')).find(function (node) { return node.textContent.includes('automatically transmits this docket'); });
  if (staleCopy) staleCopy.textContent = 'Reports appear publicly after they have been approved by an administrator.';
  document.querySelectorAll('p').forEach(function (node) {
    if (node.textContent.includes('immediately alert 6 local veterinary clinics')) node.textContent = 'Submit a report for administrator review and public visibility after approval.';
    if (node.textContent.includes('Your personal phone and email remain private')) node.textContent = 'The report contact number is included in the approved public report, as defined by the current API.';
  });

  function contextPath() {
    const marker = window.location.pathname.indexOf('/stitch/');
    return marker >= 0 ? window.location.pathname.slice(0, marker) : '';
  }
  function escapeHtml(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (character) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[character];
    });
  }

  function render(reports) {
    if (!reports.length) {
      grid.innerHTML = '<p class="font-body-md text-body-md text-on-surface-variant" role="status">No approved Lost &amp; Found reports are available.</p>';
      return;
    }
    grid.innerHTML = reports.map(function (report) {
      const lost = report.reportType === 'LOST';
      const category = report.speciesCode + ' ' + (new Date(report.eventDate) > Date.now() - 14 * 86400000 ? 'recent' : '');
      const date = new Date(report.eventDate);
      const imageUrl = contextPath() + '/api/lost-found/' + encodeURIComponent(report.id) + '/photo';
      return '<article class="pet-card group bg-surface-container-lowest rounded-lg p-space-md shadow-md flex flex-col justify-between transition-all duration-300 hover:-translate-y-1 hover:shadow-xl cursor-pointer" data-report-id="' + escapeHtml(report.id) + '" data-category="' + escapeHtml((lost ? 'lost ' : 'found ') + category.toLowerCase()) + '" tabindex="0" role="button">' +
        '<div><div class="relative w-full h-52 rounded-DEFAULT overflow-hidden mb-space-sm bg-surface-container">' +
        '<img class="w-full h-full object-cover group-hover:scale-105 transition-transform duration-500" alt="Photo for ' + escapeHtml(report.animalName || 'unidentified animal') + '" src="' + imageUrl + '">' +
        '<div class="absolute top-2 left-2"><span class="px-2.5 py-1 rounded-full ' + (lost ? 'bg-secondary-container text-on-secondary' : 'bg-primary-container text-on-primary') + ' font-label-sm text-label-sm font-bold shadow-sm">' + (lost ? 'LOST' : 'FOUND') + ' • ' + escapeHtml(report.status) + '</span></div></div>' +
        '<div class="flex items-baseline justify-between mb-1"><h3 class="font-headline-sm text-headline-sm text-on-surface group-hover:text-primary transition-colors">' + escapeHtml(report.animalName || 'Unidentified animal') + '</h3>' +
        '<span class="font-label-sm text-label-sm text-secondary font-semibold">' + (Number.isNaN(date.getTime()) ? escapeHtml(report.eventDate) : escapeHtml(date.toLocaleDateString())) + '</span></div>' +
        '<p class="font-body-md text-body-md text-on-surface-variant mb-space-sm">' + escapeHtml(report.speciesCode) + ' • ' + escapeHtml(report.breedCode) + '</p>' +
        '<div class="space-y-1.5 mb-space-md text-on-surface-variant font-body-sm text-body-sm"><div class="flex items-center gap-1.5"><span translate="no" class="material-symbols-outlined text-[16px] text-primary">location_on</span><span class="truncate">' + escapeHtml(report.location) + '</span></div>' +
        '<p class="line-clamp-3">' + escapeHtml(report.description) + '</p></div></div>' +
        '<div class="pt-space-sm bg-surface-container-low -mx-space-md -mb-space-md p-space-md rounded-b-lg flex items-center justify-between"><span class="font-label-sm text-label-sm text-primary font-semibold">Approved community report</span><span class="font-label-md text-label-md text-on-surface font-semibold">View details</span></div></article>';
    }).join('');
  }

  function open(report) {
    const modal = document.getElementById('petDrawerModal');
    const image = document.getElementById('drawerImage');
    const contact = document.getElementById('contactToast');
    document.getElementById('drawerName').textContent = report.animalName || 'Unidentified animal';
    document.getElementById('drawerBadge').textContent = report.reportType + ' • ' + report.status;
    document.getElementById('drawerBadge').className = 'px-3 py-1 rounded-full font-label-sm text-label-sm font-bold ' + (report.reportType === 'LOST' ? 'bg-secondary-container text-on-secondary' : 'bg-primary-container text-on-primary');
    document.getElementById('drawerTag').textContent = 'Report #' + report.id;
    document.getElementById('drawerBreed').textContent = report.speciesCode + ' • ' + report.breedCode;
    document.getElementById('drawerReward').textContent = '';
    document.getElementById('drawerTime').textContent = report.eventDate;
    document.getElementById('drawerLocation').textContent = report.location;
    document.getElementById('drawerMicrochip').textContent = 'Contact: ' + (report.contactPhone || 'Not provided');
    document.getElementById('drawerDetails').textContent = report.description;
    image.src = contextPath() + '/api/lost-found/' + encodeURIComponent(report.id) + '/photo';
    image.alt = 'Photo for ' + (report.animalName || 'unidentified animal');
    contact.classList.add('hidden');
    contact.textContent = '';
    const actionArea = contact.parentElement;
    actionArea.querySelectorAll('[data-real-contact]').forEach(function (node) { node.remove(); });
    const phoneNumber = String(report.contactPhone || '').replace(/[^+\d]/g, '');
    if (/^\+?\d{6,}$/.test(phoneNumber)) {
      const callLink = document.createElement('a');
      callLink.dataset.realContact = 'true';
      callLink.href = 'tel:' + phoneNumber;
      callLink.className = 'inline-flex px-space-md py-2 rounded-full bg-primary text-on-primary font-label-md text-label-md';
      callLink.textContent = 'Call reporter';
      actionArea.appendChild(callLink);
    }
    modal.classList.remove('hidden');
    modal.classList.add('flex');
  }

  grid.addEventListener('click', function (event) {
    const card = event.target.closest('[data-report-id]');
    if (card) open(window.PawCareLostFoundReports.get(Number(card.dataset.reportId)));
  });
  grid.addEventListener('keydown', function (event) {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    const card = event.target.closest('[data-report-id]');
    if (card) { event.preventDefault(); open(window.PawCareLostFoundReports.get(Number(card.dataset.reportId))); }
  });

  window.PawCareLostFoundReports = { get: function (id) { return window.PawCareLostFoundReports.items.get(id); }, items: new Map() };
  async function loadReports() {
    status.textContent = 'Loading approved reports…';
    try {
      const response = await fetch(contextPath() + '/api/lost-found', { headers: { Accept: 'application/json' } });
      if (!response.ok) throw new Error('Could not load approved reports.');
      const reports = await response.json();
      window.PawCareLostFoundReports.items = new Map(reports.map(function (report) { return [Number(report.id), report]; }));
      render(reports);
    } catch (error) {
      grid.innerHTML = '<p class="font-body-md text-error" role="alert">' + escapeHtml(error.message) + '</p><button type="button" class="px-space-md py-2 rounded-full bg-primary text-on-primary font-label-lg" data-retry-reports>Try again</button>';
    }
  }
  grid.addEventListener('click', function (event) {
    if (event.target.closest('[data-retry-reports]')) loadReports();
  });
  loadReports();
})();
