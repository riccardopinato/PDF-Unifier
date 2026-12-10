# PDF Unifier — Google Play documentazione preliminare

Baseline `03acc73ad8122a8aac4ee1c728f9875791bb4c49`. **Tutti i gate applicabili NON VERIFICATI.** Basato sulla Checklist Play App Factory del 9 dicembre 2026; questo è inventario sorgente, non verifica del pacchetto pubblicato.

## Obblighi specifici
- [ ] BLOCCO identità: package ID AI Studio com.aistudio.pdfunifier.bkmwzq e namespace com.example; confermare account/signer e stabilità prima della prima pubblicazione.
- [ ] Dipendenze Google Mobile Ads, Firebase AI e App Check già dichiarate: non indicare nessuna raccolta dati senza ispezione esatta degli SDK/uso API in release.
- [ ] Documenti PDF potenzialmente personali e generazione AI: verificare se pagine/testo/dati sono inviati a fornitori remoti, retention, privacy e disclosure; non assumere unione sempre offline.
- [ ] Consent UMP e app-ads.txt richiesti quando gli annunci sono davvero abilitati; SDK presente non prova una campagna attiva.

## Checklist obbligatoria generica
- [ ] Identità sviluppatore, categoria, merchant, fisco, trader UE/UK e prezzo/mercati deliberati dal titolare.
- [ ] Package stabile, targetSdk almeno API36 per smartphone nella policy 2026, firma/upload key e AAB con SHA verificati.
- [ ] Inventario SDK transitivi, dati locali/remoti, policy privacy HTTPS pubblica + link in-app, GDPR/retention/account deletion quando dovuto.
- [ ] Modulo Play Data Safety, ads e consenso, Billing se attivo, permessi/FGS speciali quando inclusi nell'esatto manifest unificato.
- [ ] Test veri su dispositivo, test Play install, eventuale closed testing e accessi per revisori.
- [ ] Titoli/descrizioni localizzati, diritti asset, screenshot reali, icona 512 e feature graphic 1024x500.
- [ ] Piano di manutenzione/rimborsi, supporto e risposta incidenti dopo la pubblicazione.

Flag di capacità **provvisori**: `{"accounts":false,"ads":true,"in_app_purchases":false,"cloud_sync":false,"foreground_service":false,"sensitive_permissions":false}`. Nessun link esterno o informazione fiscale viene inventato. Non importare scelte o privacy policy di altre app.

## P2 — bozza scheda Store basata sulle sorgenti (10/12/2026)

`release-kit/PLAY_LISTING_DRAFT.md` prepara IT/EN le funzioni PDF implementate, ma non approva la descrizione per Google Play. In particolare, la presenza di dipendenze Mobile Ads/Firebase e di accesso Internet richiede una verifica dei flussi dati effettivi: nessuna promessa di trattamento interamente offline, nessuna attestazione sulla privacy o sugli annunci. I gate rimangono `NOT_VERIFIED`; firma, dispositivo, Data Safety, policy HTTPS e Play Console restano prove esterne.
