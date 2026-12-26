import 'dart:async';
import 'dart:io';
import 'dart:math';
import 'dart:convert';
import 'package:flutter/foundation.dart' show kIsWeb;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:url_launcher/url_launcher.dart';
import 'package:share_plus/share_plus.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:path_provider/path_provider.dart';
import 'package:connectivity_plus/connectivity_plus.dart';

const String kVersion   = '3.8.7';

const String kBuild     = '3.8.7';
const String kDeveloper = 'Odino';

const bool kProvaPasso  = true;

bool? gVersionePlay;

const int kLegaleRev    = 2;

const String kLegaleRevTesto = '2.1';
const String kDonateUrl = 'https://ko-fi.com/pharosapp';
const String kGithubUrl = 'https://github.com/odino-pharos/pharos';
const String kPlayUrl   = 'https://play.google.com/store/apps/details?id=com.pharosapp.pharos';
const Color  kEmerald   = Color(0xFF0A6441);
const Color  kEmeraldDk = Color(0xFF074D31);
const Color  kEmeraldLt = Color(0xFF13A868);
const Color  kGold      = Color(0xFFD4AF37);
const Color  kPale      = Color(0xFFF0FAF5);

const String kPharosMail = 'pharosapp.dev@gmail.com';

const Color  kAcc1 = Color(0xFF2F6D4F);
const Color  kAcc2 = Color(0xFFD9A441);
const Color  kAcc3 = Color(0xFF3F8A63);
const Color  kAcc4 = Color(0xFF8BB69D);
const Color  kAcc5 = Color(0xFF6F9FB8);
const Color  kAcc6 = Color(0xFF9A8F80);
const Color  kAcc7 = Color(0xFFF0C674);

Color glifoSu(Color fondo) => fondo.computeLuminance() > 0.179 ? const Color(0xFF1D2B24) : Colors.white;

String motivoMaturita(Map? s, bool it) {
  final maturo = (s?['maturita'] as String?) == 'MATURO';
  final v = (s?['validate'] as int?) ?? 0;
  final pct = (s?['coperturaPct'] as num?)?.toDouble() ?? -1;
  final minPct = (s?['coperturaMinPct'] as num?)?.toDouble() ?? 80;
  final cop = s?['copertura'] == true;
  final smentite = s?['smentiteEccessive'] == true;
  final p = pct >= 0 ? '${pct.round()}%' : (it ? 'non ancora misurate' : 'not measured yet');
  if (maturo) return it ? '$v famiglie decidono (ne bastano 2).' : '$v families decide (2 are enough).';
  if (smentite) return it ? 'Di recente il GPS ha smentito il modello troppe volte: riparte con prudenza.'
                          : 'Recently the GPS contradicted the model too often: it starts again carefully.';
  if (v < 2) return it ? '$v ${v == 1 ? 'famiglia decide' : 'famiglie decidono'}: ne servono 2. Ogni tragitto con il GPS insegna.'
                       : '$v ${v == 1 ? 'family decides' : 'families decide'}: 2 are needed. Every trip with GPS teaches.';
  if (!cop) return it
      ? '$v famiglie decidono, ma il telefono ha passato ancora troppo tempo in situazioni che non conosce (conosciute: $p, ne servono almeno ${minPct.round()}%).'
      : '$v families decide, but the phone has still spent too much time in situations it does not know (known: $p, at least ${minPct.round()}% needed).';
  return it ? '$v famiglie decidono.' : '$v families decide.';
}

bool impostazioniBloccate() => AppSettings.lockSettings && appState.avgSpeed >= AppSettings.threshold;

const double kScalaMin = 1.0, kScalaMax = 1.5;

const Color kGrpProtezione = Color(0xFF2F6D4F);
const Color kGrpAvvisi     = Color(0xFFD9A441);
const Color kGrpTragitti   = Color(0xFF4F7FB8);
const Color kGrpEsperienza = Color(0xFF8A6FB8);
const Color kGrpAspetto    = Color(0xFF3E9A9A);
const Color kGrpLeggere    = Color(0xFF9A8F80);
const Color kGrpProgetto   = Color(0xFFC0675A);

const Color kAzzurro = Color(0xFF6F9FB8);

const Color kVerdeTasto = Color(0xFF13A868);

const Color kVerdeStato = Color(0xFF13A868);

const Color kGrpSostieni = Color(0xFFB8733A);

void mostraInfo(BuildContext context, String titolo, String testo) {
  showModalBottomSheet<void>(context: context, showDragHandle: true, isScrollControlled: true,
    builder: (ctx) => SafeArea(child: GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: () => Navigator.pop(ctx),
      child: SingleChildScrollView(padding: const EdgeInsets.fromLTRB(24, 0, 24, 28), child: Column(
        crossAxisAlignment: CrossAxisAlignment.start, mainAxisSize: MainAxisSize.min, children: [
        Text(titolo, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600)),
        const SizedBox(height: 10),
        Text(testo, style: const TextStyle(fontSize: 15, height: 1.45)),
      ])))));
}

Widget tastoInfo(BuildContext context, String titolo, String testo) => IconButton(
  icon: const Icon(Icons.info_outline, size: 20), color: Colors.grey,
  visualDensity: VisualDensity.compact,
  tooltip: AppSettings.language == 'it' ? 'Spiegazione' : 'Explanation',
  onPressed: () => mostraInfo(context, titolo, testo));

class Riga extends StatelessWidget {
  final String titolo;
  final String? info;
  final Widget? destra;
  final Widget? sotto;
  final VoidCallback? onTap;
  final bool abilitata;
  const Riga({super.key, required this.titolo, this.info, this.destra, this.sotto, this.onTap, this.abilitata = true});
  @override
  Widget build(BuildContext context) {
    final corpo = Padding(padding: const EdgeInsets.fromLTRB(16, 6, 12, 6), child: Column(
      crossAxisAlignment: CrossAxisAlignment.start, children: [

      ConstrainedBox(constraints: const BoxConstraints(minHeight: 44), child: Row(children: [
        Expanded(child: Text(titolo, style: TextStyle(fontSize: 15, fontWeight: FontWeight.w500,
            color: abilitata ? null : Colors.grey))),
        if (destra != null) destra!,
        SizedBox(width: 40, child: info != null ? tastoInfo(context, titolo, info!) : null),
      ])),
      if (sotto != null) Padding(padding: const EdgeInsets.only(bottom: 6), child: sotto!),
    ]));
    if (onTap == null) return corpo;
    return InkWell(onTap: abilitata ? onTap : null, child: corpo);
  }
}

List<Widget> righeConLinee(List<Widget> righe) => [
  for (var i = 0; i < righe.length; i++) ...[
    if (i > 0) Divider(height: 1, thickness: 0.6, indent: 16, endIndent: 12, color: Colors.grey.withOpacity(0.25)),
    righe[i],
  ],
];

String etichettaVersione() =>
    'Φάρος v$kVersion${gVersionePlay == false ? ' · ${L.t('versione_prova')}' : ''} · by $kDeveloper';

class _Avviso {
  final Color colore;
  final IconData icona;
  final String titolo;
  final String testo;
  final String? extra;
  final String? tasto;
  final VoidCallback? azione;
  final VoidCallback? capito;
  const _Avviso({required this.colore, required this.icona, required this.titolo, required this.testo,
      this.extra, this.tasto, this.azione, this.capito});
}

const Widget kFreccia = Icon(Icons.chevron_right, color: Colors.grey);

class L {
  static String _lang = 'it';
  static void setLang(String l) => _lang = l;
  static String t(String k) => _s[_lang]?[k] ?? _s['it']![k] ?? k;

  static const Map<String, Map<String, String>> _s = {
    'it': {

      'gps_active':   'GPS attivo',
      'gps_inactive': 'GPS in attesa: si accende quando serve',
      'gps_disabled': 'GPS spento',
      'state_idle':   'In attesa',
      'state_drive':  'In guida',
      'state_slow':   'Rallentando',
      'state_ready':  'Sei arrivato?',
      'vpn_on':       'Dati bloccati',
      'vpn_off':      'Dati liberi',
      'nav_free':     'Navigatori e musica liberi',
      'vpn_denied':   'Permesso VPN negato — il blocco dati non funzionerà. Riavvia l\'app per riprovare.',
      'gps_lost':     'Segnale GPS assente',
      'gps_searching':'Ricerca segnale GPS…',
      'reactivate':   'Avvia Φάρος ora',
      'pausa_fino':   'In pausa fino alle',
      'pausa_sub':    'Hai riavuto i dati con la barra rossa o con il gesto d\'emergenza: alla scadenza l\'ascolto automatico riparte da solo.',
      'riprendi':     'Riprendi ora',
      'ascolto_on':   'Ascolto automatico attivo: Φάρος parte da sola quando guidi.',
      'set_ia':       'Assistenti IA alla guida',
      'set_ia_sub':   'Gemini, ChatGPT, Claude, Copilot, NotebookLM restano collegati durante la guida',
      'set_ia_avviso':'Gli assistenti IA restano collegati solo per l\'uso a VOCE. Φάρος non può separare la voce dallo schermo: leggere o scrivere sul telefono mentre guidi resta vietato dal Codice della strada ed è pericoloso. Usali solo con i comandi vocali.',
      'set_ia_ok':    'Ho capito, attiva',
      'annulla':      'Annulla',

      'term_tit':     'Terminare Φάρος?',
      'term_testo':   'Φάρος si spegne del tutto e non ripartirà da sola finché non riapri l\'app.',
      'term_blocco':  'Il blocco dei dati si spegne subito.',
      'term_batt':    'Se la lasci accesa consuma pochissimo: in attesa usa solo i sensori di movimento e accende il GPS solo quando sembra che tu stia guidando.',
      'term_si':      'Termina',
      'hello':        'Ciao',
      'motto_1':      'Un faro acceso per chi ti aspetta.',
      'motto_2':      'La strada merita i tuoi occhi.',
      'motto_3':      'Guida tu. Al resto pensa Φάρος.',
      'motto_4':      'La migliore tecnologia è quella che non si nota.',
      'motto_5':      'Un faro non insegue nessuno. Fa luce.',
      'motto_6':      'Arrivare è l\'unica notifica che conta.',
      'motto_7':      'Il silenzio, mentre guidi, è un regalo.',
      'motto_8':      'Chi ti aspetta preferisce te a un messaggio.',
      'motto_9':      'La strada davanti. Il resto può attendere.',
      'motto_10':     'Quando distrai lo sguardo mentre guidi, ricordati di Φάρος.',
      'set_voice':    'Annunci vocali',
      'set_voice_sub':'Voce di sistema: dati bloccati, ripristinati, arrivo',
      'set_voice_rate':'Velocità della voce',

      'set_avvisi':   'Avvisi',
      'set_avvisi_sub':'Come Φάρος ti dice che i dati sono bloccati o liberi. Mai durante una telefonata.',
      'avv_voce':     'Voce',
      'avv_suoni':    'Suoni',
      'avv_nessuno':  'Nessuno',
      'avv_suoni_sub':'Glissando di pianoforte che scende = dati bloccati · che sale = dati ripristinati',
      'avv_prova_su': 'Prova: blocco',
      'avv_prova_giu':'Prova: sblocco',
      'avv_vol':      'Volume dei suoni',

      'avv_pagina_sub':'Voce, suoni o nessuno · un interruttore per ogni messaggio',
      'avv_g_guida':  'Durante la guida',
      'avv_g_attesa': 'In attesa (batteria e calore)',
      'avv_m_vpn_on': 'Dati bloccati',
      'avv_m_vpn_on_s':'«Flusso dati interrotto», all\'inizio del blocco',
      'avv_m_vpn_off':'Dati ripristinati',
      'avv_m_vpn_off_s':'«Flusso dati ripristinato», alla fine del blocco',
      'avv_m_ready':  'Arrivo',
      'avv_m_ready_s':'«Se sei arrivato, tocca Fine guida», quando l\'auto è ferma da qualche minuto',
      'avv_m_batt_r': 'Batteria quasi scarica',
      'avv_m_batt_r_s':'A 20%: Φάρος resta attiva risparmiando energia',
      'avv_m_caldo_r':'Telefono caldo',
      'avv_m_caldo_r_s':'Φάρος resta attiva risparmiando energia',
      'avv_m_batt_f': 'Batteria al minimo',
      'avv_m_batt_f_s':'A 10%: l\'avvio automatico si ferma',
      'avv_m_caldo_f':'Telefono troppo caldo',
      'avv_m_caldo_f_s':'L\'avvio automatico si ferma finché il telefono non si raffredda',
      'avv_m_spenti': 'Avvisi su «Nessuno»: tutti in silenzio',
      'avv_m_nosuono':'In «Suoni» questo messaggio non ha un suono: resta solo la notifica',
      'avv_nota':     'Spegnere un avviso toglie solo la voce o il suono: quello che Φάρος fa non cambia (per esempio la pausa con la batteria al minimo avviene lo stesso). Le notifiche scritte e gli avvisi rossi restano sempre. Con il «Non disturbare» del telefono acceso, e durante una telefonata, Φάρος tace.',

      'gst_t':        'Il gesto ti è chiaro?',
      'gst_mai':      'Non hai ancora messo in pausa il blocco.',
      'gst_ultimo':   'Ultima pausa del blocco (gesto o barra rossa): {D}.',
      'gst_come':     'È pensato per le emergenze e il diario registra ogni uso. Con il blocco attivo: impugna il telefono e scuotilo con forza avanti e indietro, ruotando il polso, per 2–3 secondi. Una vibrazione conferma; il blocco si ferma per 15 minuti.',
      'gst_si':       'Sì, è chiaro',
      'gst_rivedi':   'Non ancora: apri il manuale',

      'avv_blocc_t':  'Il telefono non lascia ripartire Φάρος',
      'avv_blocc_b':  'Misurato: dopo l\'ultima accensione del telefono ({D}) Android non ha fatto ripartire Φάρος. Finché non si sistema, dopo ogni accensione Φάρος resta ferma fino a quando apri l\'app.',
      'avv_ancora_b': 'Misurato: anche dopo la correzione, all\'ultima accensione ({D}) Android non ha fatto ripartire Φάρος. Proviamo la pagina successiva.',
      'avv_pagina':   'Tocca «Sistema»: si apre la pagina «{P}». Lì consenti a Φάρος di avviarsi da sola (o togli le restrizioni). La verifica avviene da sola alla prossima accensione del telefono.',
      'avv_sistema':  'Sistema',
      'avv_aperta':   'Aperta: {P}. Consenti a Φάρος di avviarsi da sola, poi torna qui. La verifica avviene alla prossima accensione del telefono.',
      'avv_nonaperta':'Questa pagina non si apre su questo telefono. Cerca nelle impostazioni del telefono «avvio automatico» o «batteria» per Φάρος.',
      'avv_risolto_t':'Avvio sistemato',
      'avv_risolto_b':'Verificato: all\'ultima accensione del telefono Android ha fatto ripartire Φάρος da sola.',
      'avv_manuale_t':'Su questo telefono Φάρος non riparte da sola',
      'avv_manuale_b':'Misurato su {N} accensioni di fila: Android non fa ripartire Φάρος da sola, nemmeno con il controllo periodico. Dipende dalle impostazioni di questo telefono. Dopo ogni spegnimento o riavvio apri Φάρος a mano: finché non la apri resta ferma.',
      'sal_t_ko':     'Φάρος non può partire',
      'sal_t_rischio':'Φάρος può partire in ritardo',
      'sal_t_incerta':'Non riesco a verificare tutto',
      'sal_incerta_b':'Android non mi lascia leggere queste voci: non posso dirti che è tutto a posto.',
      'sal_nonserve': 'Nessuna rete mobile attiva in questo momento: Φάρος non serve ora. È solo un\'informazione: non cambia nulla.',
      'sal_fix':      'Sistema',
      'sal_posizione':'Posizione precisa',
      'sal_posizione_sempre':'Posizione «sempre»',
      'sal_gps':      'GPS acceso',
      'sal_vpn':      'Permesso VPN',
      'sal_sentinella':'Ascolto automatico',
      'sal_notifiche':'Notifiche',
      'sal_batteria': 'Batteria senza restrizioni',
      'sal_risparmio':'Risparmio energetico spento',
      'sal_ripartenza':'Ripartenza dopo lo spegnimento',
      'sal_attivita': 'Attività fisica',

      'st_tit_ko':     'Φάρος non può partire',
      'st_tit_rischio':'Φάρος può partire in ritardo',
      'st_tit_info':   'Stato di Φάρος',
      'st_tit_avvio':  'Dopo l\'accensione del telefono serve aprire Φάρος',
      'st_gps_t':      'Posizione spenta',
      'st_gps_f':      'Φάρος riconosce la guida con il GPS: con la posizione spenta Φάρος non può partire.',
      'st_gps_b':      'Attiva la posizione',
      'st_vpn_t':      'Permesso VPN mancante',
      'st_vpn_f':      'Senza questo permesso Φάρος non può bloccare i dati mentre guidi.',
      'st_vpn_b':      'Concedi il permesso',
      'st_vpn_dopo':   'Un\'altra VPN è accesa: per non spegnerla, Φάρος ti chiederà il permesso durante la guida.',
      'st_vpn_sicura': 'La VPN di Φάρος non legge i tuoi dati: lavora solo sul telefono e li ferma senza leggerli, registrarli né inviarli a nessuno.',
      'st_altra_vpn_t':'Un\'altra VPN è attiva',
      'st_altra_vpn_f':'Android consente una sola VPN alla volta: con un\'altra VPN accesa Φάρος non può bloccare i dati. Spegnila prima di guidare.',
      'st_altra_vpn_b':'Apri le impostazioni VPN',
      'st_posizione_t':'Posizione precisa disattivata',
      'st_posizione_f':'Con la posizione approssimativa Φάρος non può misurare la velocità, quindi non può partire.',
      'st_posizione_b':'Attiva la posizione precisa',
      'st_posizione_sempre_t':'Posizione non consentita «sempre»',
      'st_posizione_sempre_f':'Senza «Consenti sempre» Φάρος non vede la guida a schermo spento, quindi non può partire da sola.',
      'st_posizione_sempre_b':'Scegli «Consenti sempre»',
      'st_sentinella_t':'Ascolto automatico fermo',
      'st_sentinella_f':'Φάρος non è in ascolto: non partirà da sola al prossimo viaggio.',
      'st_sentinella_b':'Riattiva l\'ascolto',
      'st_risparmio_gps_t':'Il risparmio energetico spegne il GPS',
      'st_risparmio_gps_f':'Con il risparmio energetico acceso Android spegne il GPS a schermo spento: Φάρος non può partire.',
      'st_risparmio_t':'Risparmio energetico del telefono acceso',
      'st_risparmio_f':'Φάρος funziona, ma il telefono può rallentarla: può partire in ritardo.',
      'st_risparmio_b':'Apri il risparmio energetico',
      'st_batteria_t': 'Batteria con restrizioni',
      'st_batteria_f': 'Android può fermare Φάρος per risparmiare batteria: può partire in ritardo o non partire.',
      'st_batteria_b': 'Togli le restrizioni',
      'st_notifiche_t':'Notifiche disattivate',
      'st_notifiche_f':'Φάρος non può avvisarti se qualcosa smette di funzionare.',
      'st_notifiche_b':'Attiva le notifiche',
      'st_attivita_t': 'Attività fisica non consentita',
      'st_attivita_f': 'Facoltativo: i passi rilevati da Android sono un testimone in più per l\'apprendimento. Senza, Φάρος funziona lo stesso.',
      'st_attivita_b': 'Consenti',
      'st_ripartenza_t':'Φάρος non riparte da sola dopo lo spegnimento',
      'st_ripartenza_f':'All\'ultima accensione del telefono Android non ha fatto ripartire Φάρος: finché non apri l\'app Φάρος resta ferma.',
      'st_ripartenza_b':'Consenti l\'avvio automatico',
      'st_inverifica': 'In verifica: alla prossima accensione del telefono Φάρος controlla da sola se riparte.',
      'st_riapri':     'Riapri la pagina',
      'st_nonserve':   'Nessuna rete attiva (né dati mobili né Wi-Fi): in questo momento Φάρος non ha nulla da bloccare. È solo un\'informazione.',

      'rt_stanotte':   'Stanotte alle {H}',
      'rt_oggi':       'Oggi alle {H}',
      'rt_ieri':       'Ieri alle {H}',
      'rt_giorno':     'Il {D} alle {H}',
      'rt_int_b2':     '{Q} l\'ascolto automatico si è fermato per {T}. Causa: {C}.',
      'rt_c_android':  'Android si è riavviato da solo (il telefono è rimasto acceso); Φάρος è ripartita da sola',
      'rt_batt':       'La batteria di Φάρος risulta con restrizioni: Android può fermarla di nuovo.',

      'reset2_title':  'Cancellare lo storico dei tragitti?',
      'reset2_body':   'Tutti i tragitti registrati verranno eliminati definitivamente. L\'operazione non è reversibile.',
      'reset2_export': 'Esporta prima',
      'reset3_title':  'Eliminare anche il riepilogo mensile?',
      'reset3_body':   'Il riepilogo mensile conserva, per ogni mese, il numero di tragitti, i chilometri percorsi e la velocità massima. Se lo mantieni, lo storico dei mesi precedenti resta disponibile.',
      'reset3_keep':   'Mantieni',
      'reset3_del':    'Elimina',
      'exp_tile':      'Esporta i tragitti (PDF)',
      'exp_tile_sub':  'Orari, durata, km e velocità massima stimata. Nessuna posizione.',
      'exp_title':     'Quale periodo esportare?',
      'exp_mese':      'Ultimo mese',
      'exp_3mesi':     'Ultimi 3 mesi',
      'exp_anno':      'Ultimo anno',
      'exp_tutto':     'Tutto',
      'exp_scegli':    'Da… a…',
      'exp_err':       'Non è stato possibile creare il PDF.',
      'exp_da':        'Da quale mese?',
      'exp_a':         'Fino a quale mese?',
      'rt_dal_al':    '(dal {A} al {B})',

      'set_cammino':  'Camminate',
      'set_cammino_sub':'Le camminate riconosciute oggi',
      'legal_title':  'Prima di iniziare',
      'legal_intro':  'Φάρος è un aiuto contro la distrazione alla guida, e funziona solo con la tua consapevolezza. Leggi e conferma questi cinque punti:',
      'legal_p1':     'Φάρος è uno strumento di AUSILIO contro la distrazione, non un dispositivo di sicurezza certificato.',
      'legal_p2':     'Il conducente resta l\'UNICO responsabile della guida e del rispetto del Codice della Strada.',
      'legal_p3':     'L\'app può malfunzionare, non attivarsi o disattivarsi in modo imprevisto. Non farvi mai affidamento esclusivo.',
      'legal_p4':     'Velocità, distanze e durate mostrate sono STIME indicative, senza valore certificativo.',
      'legal_p5':     'L\'uso avviene a tuo esclusivo rischio. Il software è fornito «così com\'è», senza garanzie (licenza GPL-3.0).',
      'legal_footer': 'Toccando «Accetto» dichiari di aver letto e compreso questi punti.',
      'avvio_rifiutato':'Φάρος non è potuta partire. Guarda l\'avviso in cima alla pagina: dice cosa manca.',
      'legal_scorri': 'Scorri fino in fondo per poter accettare',
      'legal_completo':'Leggi il testo completo',
      'legal_rev':    'Testo legale rev. {R} · Φάρος {V}',
      'legal_nuovo':  'Il testo è cambiato dall\'ultima volta: leggilo di nuovo e confermalo.',
      'legal_accept': 'Accetto e proseguo',
      'legal_refuse': 'Non accetto',
      'why_title':    'Capiamo la tua prudenza',
      'why_body':     'Questa accettazione serve a chiarire una cosa semplice: Φάρος è un aiuto, non un sostituto della tua attenzione alla guida.\n\nNessuna app può garantire la sicurezza al posto tuo: la responsabilità di guidare con prudenza resta sempre tua, come è giusto che sia.\n\nSenza questa consapevolezza condivisa, Φάρος non può accompagnarti.',
      'why_accept':   'Ho capito, torno al testo',
      'why_exit':     'Esci',
      'perm_loc_guide':'Quando Android te lo chiede, scegli «Consenti sempre». Se vedi solo «Mentre usi l\'app», tocca quella voce e poi, nelle impostazioni che si aprono, seleziona «Consenti sempre»: senza, Φάρος si ferma a schermo spento.',
      'perm_partial_t':'Permesso incompleto',
      'perm_partial_b':'Manca qualcosa: finché non è tutto verde Φάρος non può funzionare come deve. Puoi sistemarlo ora dalle impostazioni, oppure dopo: la scheda «Stato di Φάρος» in cima alla schermata principale ti porta al punto giusto, una voce alla volta.',
      'perm_open_set':'Apri impostazioni',
      'perm_later':   'Più tardi',
      'loc_limited':  'Perché Φάρος funzioni anche col telefono in tasca serve un piccolo ritocco. Tocca qui, ti guido io.',
      'gps_off':      'Il GPS è spento: Φάρος non può funzionare. Tocca per attivarlo.',
      'share_t':      'Condividi Φάρος',
      'share_msg':    'Ti consiglio Φάρος (Pharos): mentre guidi blocca i social e le distrazioni del telefono, da solo. È gratuita, senza pubblicità e non raccoglie i tuoi dati:',
      'no_conn':      'Nessuna connessione attiva. Niente da silenziare.',
      'home_farewell':'Per te e per chi ami, avvia Φάρος al prossimo viaggio. Sempre.',

      'auto_sec':      'AVVIO AUTOMATICO',
      'auto_toggle':   'Avvio automatico',
      'auto_sub':      'Φάρος riconosce da sola l\'inizio del viaggio. Consuma pochissima batteria.',
      'auto_on':       'Attivo',
      'auto_on_sub':   'Φάρος è in ascolto. Non devi ricordarti di aprirlo.',
      'auto_ko':       'Avvio automatico con problemi',
      'auto_ko_sub':   'Il sistema o un\'altra app ha fermato Φάρος su questo telefono. Riaprila: riparte da sola. Se succede spesso, controlla le impostazioni di batteria del telefono.',
      'auto_batt':     'Avvio automatico fermo — batteria al minimo',

      'auto_risp_batt':'Φάρος attiva — risparmio energetico (batteria bassa)',
      'auto_risp_temp':'Φάρος attiva — risparmio energetico (telefono caldo)',
      'auto_risp_sub': 'Φάρος resta attiva, ma controlla meno spesso.',
      'auto_temp':     'Avvio automatico fermo — telefono troppo caldo',

      'auto_driving':  'Φάρος attiva ora',
      'auto_driving_sub': 'Sei in viaggio: a fine guida l\'ascolto automatico riprende da solo.',
      'auto_test_btn': 'Prova l\'avvio automatico',
      'auto_test_sub': 'Verifica che funzioni su questo telefono',
      'auto_t_ok':     'Tutto in ordine',
      'auto_t_ok_sub': 'L\'avvio automatico è attivo e funziona su questo telefono. Φάρος riconoscerà da sola l\'inizio del viaggio.',
      'auto_t_ko':     'Qualcosa da sistemare',
      'auto_t_off':    'L\'avvio automatico non risulta attivo: riapri Φάρος per riattivarlo.',
      'auto_t_gps':    'Il GPS del telefono è spento: Φάρος non può misurare la velocità, quindi non può funzionare in nessuna modalità.',
      'auto_hibern_title': 'Φάρος può essere sospesa da Android',
      'auto_t_hibern': 'Android può sospendere Φάρος e revocarle i permessi perché la consideri "poco usata". Φάρος lavora senza essere aperta, quindi sembra inutilizzata: disattiva l\'opzione nelle impostazioni dell\'app.',
      'auto_t_accel':  'Questo telefono non ha il sensore di movimento necessario: l\'avvio automatico non può funzionare qui.',
      'auto_t_loc':    'Manca il permesso «Consenti sempre» per la posizione: senza, Φάρος non può riconoscere il viaggio a schermo spento.',
      'auto_t_batt':   'Φάρος non è esclusa dal risparmio batteria: il telefono potrebbe chiuderlo mentre è in ascolto.',
      'auto_t_dead':   'Il servizio non risulta attivo: il sistema lo ha chiuso. Riapri Φάρος: riparte da sola.',

      'rt_int_b':      'L\'ascolto automatico è rimasto interrotto per {T}. Causa: {C}.',
      'rt_da_ignoto':  'un momento imprecisato',
      'rt_c_reboot':   'riavvio del telefono',

      'rt_reboot':     'Ultimo segno di vita di Φάρος: {Q}; subito dopo il telefono si è spento o riavviato. {R} si è riacceso e {S}. A telefono spento Φάρος non può funzionare.',
      'rt_reboot_lungo':'Ultimo segno di vita di Φάρος: {Q}. {R} il telefono si è riacceso e {S}. In mezzo Φάρος non era attiva: il telefono era spento, oppure Android l\'aveva fermata prima.',
      'rt_reboot_sola':'Φάρος è ripartita da sola',
      'rt_reboot_app': 'Φάρος è ripartita quando hai aperto l\'app',
      'rt_reboot_nd':  'Φάρος è ripartita',
      'rt_c_crash':    'errore dell\'app',
      'rt_c_mem':      'memoria del telefono',
      'rt_c_user':     'chiusura dell\'app',
      'rt_c_termina':  'l\'avevi terminata tu',
      'rt_c_sys':      'chiusura da parte del sistema',
      'rt_c_upd':      'aggiornamento dell\'app',
      'rt_c_nd':       'non determinabile',
      'rt_ok':         'Ho capito',
      'perm_missing':  'Manca qualche consenso: senza, Φάρος può non partire. Tocca qui per completarli.',
      'locguide_title':'Nessun problema — bastano tre passaggi',
      'locguide_intro':'Perché Φάρος funzioni anche quando il telefono è in tasca o lo schermo è spento, Φάρος ha bisogno che la posizione sia sempre disponibile. È semplice:',
      'locguide_s1':  'Tocca il pulsante qui sotto: si aprirà la pagina di Android.',
      'locguide_s2':  'Tocca «Autorizzazioni», poi «Posizione».',
      'locguide_s3':  'Scegli «Consenti sempre».',
      'locguide_note':'Tutto qui. Nessun dato lascia il tuo telefono: la posizione serve solo a capire quando stai guidando.',
      'locguide_btn': 'Apri le impostazioni',
      'locguide_close':'Ho capito',
      'thanks_title': 'Grazie a…',
      'thanks_body':  'A Enzo, che per primo ha creduto in me ed ha viaggiato con Φάρος.\n\nE soprattutto alla mia famiglia, per il tempo che le ho sottratto: ogni riga di questo codice è anche un po\' vostra.',
      'closing_in':   'Φάρος si chiuderà tra',
      'emergency':    'RIATTIVA DATI',
      'emergency_hint':'Scorri verso destra per riavere i dati: il blocco si ferma per 15 minuti',
      'emergency_done':'Dati riattivati. Fra 15 minuti l\'ascolto automatico riparte da solo.',
      'perm_title':   'Permessi necessari',
      'perm_intro':   'Per funzionare durante la guida Φάρος ha bisogno di alcuni permessi. Ecco a cosa serve ciascuno:',
      'perm_loc':     'Posizione (sempre)',
      'perm_loc_d':   'Per rilevare la velocità anche con lo schermo spento o l\'app in background. Scegli "Consenti sempre".',
      'perm_vpn':     'Connessione VPN',
      'perm_vpn_d':   'Per bloccare i dati mobili durante la guida. La VPN è locale e non invia nulla a nessuno.',
      'perm_notif':   'Notifiche',
      'perm_battery': 'Disattiva ottimizzazione batteria',
      'perm_battery_d':'Alcuni telefoni spengono le app in background. Questo permesso evita che Φάρος si chiuda da sola durante la guida.',
      'perm_grant':   'Concedi permessi',
      'perm_skip':    'Più tardi',
      'btn_end':      'Fine guida',
      'btn_sessions': 'Tragitti di oggi',
      'btn_sessions_hide': 'Nascondi tragitti',

      'sess_empty':   'Nessun tragitto registrato oggi',
      'sess_min':     'min',
      'sess_km':      'km',
      'sess_dur':     'Durata',
      'sess_max':     'max',
      'sess_avg':     'media',
      'prova_sec':    'PROVA',
      'prova_gps':    'Simula GPS non funzionante',
      'prova_gps_sub':'Butta i dati del GPS anche se la posizione è accesa: serve a provare se Φάρος se la cava con i soli sensori. Da tenere spento nell\'uso normale.',
      'prova_gps_on': 'Prova senza GPS ATTIVA — i tragitti non avranno km né velocità, e il riconoscimento della guida è meno preciso.',
      'spento_da':    'Φάρος è rimasta spenta per circa {T}. Il tuo telefono ha chiuso la sorveglianza in background: in quel periodo Φάρος non era attiva.',

      'week_sess':    'tragitti questa settimana',
      'week_km':      'km percorsi',
      'week_h':       'ore di guida',

      'reset_title':  'Cancellare tutti i tragitti?',
      'reset_body':   'Questa azione non può essere annullata.',
      'reset_btn':    'Cancella',
      'reset_cancel': 'Annulla',
      'last_reset':   'Ultimo reset',
      'never':        'mai',

      'onb_skip':  'Salta', 'onb_next': 'Avanti', 'onb_start': 'Inizia',
      'ob1_t': 'Benvenuto in Φάρος',
      'ob1_d': 'Il tuo faro digitale contro la distrazione alla guida.',
      'ob2_t': 'GPS e sensori',
      'ob2_d': 'Φάρος riconosce la guida con il GPS e i sensori di movimento del telefono. Ogni telefono è diverso: sensori, GPS e risparmio energetico possono ritardare o impedire il riconoscimento. Per questo Φάρος è un aiuto, non una garanzia.',
      'ob3_t': 'Blocco dati reale',
      'ob3_d': 'Quando guidi, Φάρος blocca il traffico dati delle altre app. Navigatori e musica (Google Maps, Waze, Spotify e altri) continuano a funzionare.',
      'ob4_t': 'Fermati, poi Fine guida',
      'ob4_d': 'Il blocco rimane attivo ai semafori. Quando sei fermo da qualche minuto appare il tasto "Fine guida" — tu decidi quando sbloccare.',
      'ob_gesto_t': 'Il gesto d\'emergenza',
      'ob_gesto_d': 'Il gesto d\'emergenza sospende il blocco per 15 minuti. È pensato per le emergenze. Il diario registra ogni uso.\n\nCome si fa: con il blocco attivo, impugna il telefono e scuotilo con forza avanti e indietro, ruotando il polso, per 2–3 secondi. Una vibrazione conferma; dopo 15 minuti l\'ascolto riparte da solo.',
      'ob5_t': 'Leggi le istruzioni',
      'ob5_d': 'Prima di partire, ti consigliamo di leggere il manuale d\'uso: lo trovi nelle Impostazioni. Spiega ogni funzione in pochi minuti.',

      'set_t':         'Impostazioni',
      'set_personal':  'PERSONALE',
      'set_name':      'Il tuo nome',
      'set_name_hint': 'Come ti chiamiamo?',
      'set_lang':      'Lingua',
      'set_appear':    'ASPETTO',
      'set_dark':      'Tema scuro',
      'set_drive':     'BLOCCO',
      'set_thresh':    'Velocità di attivazione',
      'set_thresh_sub':'Soglia oltre la quale parte il blocco dati',
      'set_unlock':    'Tempo per sblocco',
      'set_unlock_sub':'Minuti fermi prima che appaia "Fine guida"',
      'set_lock_set':  'Blocca impostazioni in guida',
      'set_lock_sub':  'Non modificabili sopra la soglia di velocità',
      'set_locked_msg':'Impostazioni bloccate — velocità superiore alla soglia',
      'set_data':      'DATI',
      'set_reset_all': 'Cancella tutti i tragitti',
      'fase_a_titolo': 'Apprendimento',
      'fase_a_sub': 'Come si muove il tuo telefono in auto · tocca per i dettagli',
      'fase_a_immaturo': 'Modello in apprendimento',
      'fase_a_parziale': 'Modello in apprendimento',
      'fase_a_maturo': 'Modello MATURO',
      'fase_a_famiglie': 'famiglie decidono',
      'fase_a_mai_salvato': 'Nessun dato ancora salvato',
      'fase_a_salvato_il': 'Ultimo salvataggio',

      'grp_protezione': 'Blocco',
      'grp_avvisi':     'Avvisi e voce',
      'grp_tragitti':   'Tragitti',
      'grp_telefono':   'Esperienza',
      'grp_aspetto':    'Aspetto e lingua',
      'grp_leggere':    'Da leggere',
      'grp_progetto':   'Il progetto Φάρος',
      'share_sub':      'Un QR code da far inquadrare, oppure il link da inviare',
      'share_qr_sub':   'Inquadra il codice con la fotocamera: si apre la pagina di Φάρος su Google Play.',
      'share_invia':    'Invia il link',
      'share_dopo':     'Il codice porta alla pagina di Google Play: funziona quando Φάρος è pubblicata.',
      'pro_t':          'Φάρος per aziende e organizzazioni?',
      'pro_sub':        'Stiamo valutando una versione pensata per flotte, autoscuole e altre realtà. Ti interesserebbe?',
      'pro_btn':        'Faccelo sapere →',
      'pro_oggetto':    'Interesse per Φάρος aziende',
      'lic_testo':      'Φάρος è software libero: il codice sorgente è pubblico e chiunque può leggerlo e verificarlo.\n\nΦάρος usa anche librerie libere di altri autori, ciascuna con la propria licenza (fra queste, il disegno del QR code).',
      'lic_apri':       'Apri il codice',
      'chiudi':         'Chiudi',

      'h_rt_tit':       'Ascolto interrotto',
      'h_auto_t':       'Modalità automatica attiva',
      'h_auto_s':       'Φάρος parte da sola quando guidi.',
      'h_ferma_t':      'Ascolto automatico fermo',
      'h_ferma_s':      'Φάρος non parte da sola: tocca «Avvia Φάρος ora».',
      'h_pausa_s':      'Poi riparte da sola.',
      'h_pronta_t':     'Φάρος pronta',
      'h_pronta_s':     'Si attiva appena superi i {S} km/h.',
      'h_attiva_t':     'Φάρος attiva',
      'h_vel_nd':       'velocità non disponibile',
      'h_tragitti':     'I tuoi tragitti',
      'h_info_auto':    'Φάρος ascolta i sensori del telefono anche ad app chiusa. Quando il movimento somiglia a quello di un veicolo accende il GPS per pochi secondi: se superi la tua soglia di velocità, blocca i dati dei social.',
      'h_info_guida':   'I dati dei social sono bloccati; navigatori, musica e telefonate restano liberi. Per riavere subito i dati, trascina la barra rossa in basso: il blocco si ferma per 15 minuti, poi l\'ascolto automatico riparte da solo.',
      'versione_prova': 'prova',
      'tr_viaggi':      'viaggi',
      'tr_km':          'km',
      'tr_ore':         'ore di guida',
      'tr_vuoto':       'Nessun tragitto in questo periodo.',
      'tr_riassunti':   'Mesi riassunti',
      'tr_riassunti_i': 'Il telefono conserva il dettaglio degli ultimi 500 tragitti. Quelli più vecchi, e quelli cancellati scegliendo «Mantieni», restano solo nei totali di ogni mese: numero di viaggi, chilometri e velocità massima stimata. Le ore non ci sono, perché il riepilogo non le conserva.',
      'tr_mese_riga':   '{N} viaggi · {K} km · max {M} km/h',

      'h_avvio':        'Avvio automatico',
      'h_prova':        'Prova',
      'g_soglia':       'Soglia (km/h)',
      'g_fine':         'Fine guida dopo',
      'g_blocco':       'Blocco in guida',
      'g_ia':           'Assistenti IA',
      'g_modo':         'Modo',
      'g_quali':        'Scegli gli avvisi',

      'pro_nessuna_posta': 'Non trovo un\'app di posta su questo telefono. Scrivi a questo indirizzo, anche dal computer:',
      'pro_copia':      'Copia l\'indirizzo',
      'pro_copiato':    'Indirizzo copiato',
      'sost_t':         'Sostieni Φάρος',
      'sost_titolo':    'Uno sguardo in meno sul telefono, uno in più sulla strada.',
      'sost_testo':     'Φάρος è un aiuto contro la distrazione alla guida: gratuita, senza pubblicità, e tutto ciò che impara resta sul tuo telefono. Dietro ci sono mesi di prove su strada e di lavoro fatto con cura. Se ti è utile e ti fa piacere, puoi offrire un caffè. Φάρος resta gratuita per tutti, sempre.',
      'sost_btn':       'Offri un caffè',
      'sost_nota':      'Si apre Ko-fi. Nessun obbligo, niente in cambio: solo un grazie.',
      'esp_usa':        'Oggi la usa Φάρος',
      'esp_conflitto':  'Il criterio nuovo dice che qui non distingue; Φάρος la usa ancora',
      'esp_altre':      'Non servono qui',
      'esp_altre_i':    'Queste misure hanno abbastanza dati, ma su questo telefono, con questo supporto e nelle condizioni osservate finora, non distinguono l\'auto dal resto. Decidono le altre. Si ricontrollano a ogni tragitto.',
      'esp_fase_a':     'Verifica in corso',
      'esp_fase_a_i':   'Dalla 3.8.3 Φάρος verifica ogni misura con un criterio nuovo, più severo: conta i tragitti davvero indipendenti e quanto variano da un tragitto all\'altro, non solo il numero di finestre. Lo stato di ogni riga è quello del criterio nuovo. Finché il criterio nuovo non ha dati sufficienti, Φάρος continua a usare il criterio di prima: la riga «Oggi la usa Φάρος» dice quale misura sta usando adesso. Non devi fare nulla.',
      'g_imparato':     'Cosa ha imparato',
      'g_maturo':       'Maturo',
      'g_impara':       'In apprendimento',
      'g_nota_avvisi':  'Spegnere un avviso',
      'set_about':     'INFORMAZIONI',
      'set_log':       'Invia rapporto',
      'rap_t':         'Invia il diario tecnico',
      'rap_testo':     'Contiene solo dati tecnici del telefono e dei sensori: niente posizioni, nomi o contenuti delle tue app. Serve a correggere i problemi di Φάρος e viene cancellato entro 30 giorni. Inviandolo, acconsenti a questo uso.',
      'rap_invia':     'Invia',
      'set_log_sub':   'Il diario tecnico, per capire i problemi. Nessuna posizione: contiene orari e km dei tragitti.',
      'log_empty':     'Il diario è ancora vuoto.',
      'log_subject':   'Φάρος — diario tecnico',
      'log_lines':     'righe',
      'set_version':   'Versione',
      'set_dev':       'Sviluppata da',
      'set_privacy':   'Privacy',
      'set_manual':    'Manuale d\'uso',
      'set_philosophy':'La filosofia di Φάρος',
      'set_disclaimer':'Note legali',
      'set_rate':      'Valuta su Google Play',
      'set_onb':       'Rivedi l\'introduzione',
      'donate_sec':    '♥  IL PROGETTO SIAMO NOI',
      'donate_l2':     'Senza pubblicità',

      'donate_gh':     'Codice sorgente e licenza',

      'priv_text':     'Tutti i dati rimangono esclusivamente sul dispositivo. Nessun account richiesto, nessun server, nessun dato trasmesso. Il traffico di rete bloccato dalla VPN non viene letto, registrato né analizzato.',
    },
    'en': {
      'gps_active':   'GPS active',
      'gps_inactive': 'GPS on standby: it turns on when needed',
      'gps_disabled': 'GPS is off',
      'state_idle':   'Waiting',
      'state_drive':  'Driving',
      'state_slow':   'Slowing down',
      'state_ready':  'Have you arrived?',
      'vpn_on':       'Data blocked',
      'vpn_off':      'Data free',
      'nav_free':     'Navigation & music stay free',
      'vpn_denied':   'VPN permission denied — data block will not work. Restart the app to retry.',
      'gps_lost':     'GPS signal lost',
      'gps_searching':'Searching GPS signal…',
      'reactivate':   'Start Φάρος now',
      'pausa_fino':   'Paused until',
      'pausa_sub':    'You got your data back with the red bar or the emergency gesture: when it expires, automatic listening restarts by itself.',
      'riprendi':     'Resume now',
      'ascolto_on':   'Automatic listening on: Φάρος starts by itself when you drive.',
      'set_ia':       'AI assistants while driving',
      'set_ia_sub':   'Gemini, ChatGPT, Claude, Copilot, NotebookLM stay connected while driving',
      'set_ia_avviso':'AI assistants stay connected for VOICE use only. Φάρος cannot separate voice from screen: reading or typing on the phone while driving remains forbidden by the Highway Code and is dangerous. Use them only with voice commands.',
      'set_ia_ok':    'I understand, enable',
      'annulla':      'Cancel',
      'term_tit':     'Stop Φάρος?',
      'term_testo':   'Φάρος switches off completely and will not start again by itself until you reopen the app.',
      'term_blocco':  'The data block turns off at once.',
      'term_batt':    'If you leave it on it uses very little battery: while waiting it only uses the motion sensors and turns on GPS only when it looks like you are driving.',
      'term_si':      'Stop',
      'hello':        'Hi',
      'motto_1':      'A lighthouse lit for those who wait for you.',
      'motto_2':      'The road deserves your eyes.',
      'motto_3':      'You drive. Φάρος minds the rest.',
      'motto_4':      'The best technology is the one you never notice.',
      'motto_5':      'A lighthouse chases no one. It gives light.',
      'motto_6':      'Arriving is the only notification that matters.',
      'motto_7':      'Silence, while driving, is a gift.',
      'motto_8':      'Those who wait for you prefer you to a message.',
      'motto_9':      'The road ahead. The rest can wait.',
      'motto_10':     'When you take your eyes off the road, remember Φάρος.',
      'set_voice':    'Voice announcements',
      'set_voice_sub':'System voice: data blocked, restored, arrival',
      'set_voice_rate':'Voice speed',
      'set_avvisi':   'Alerts',
      'set_avvisi_sub':'How Φάρος tells you data is blocked or free. Never during a phone call.',
      'avv_voce':     'Voice',
      'avv_suoni':    'Sounds',
      'avv_nessuno':  'None',
      'avv_suoni_sub':'Piano glissando falling = data blocked · rising = data restored',
      'avv_prova_su': 'Test: block',
      'avv_prova_giu':'Test: unblock',
      'avv_vol':      'Sound volume',

      'avv_pagina_sub':'Voice, sounds or none · a switch for each message',
      'avv_g_guida':  'While driving',
      'avv_g_attesa': 'On standby (battery and heat)',
      'avv_m_vpn_on': 'Data blocked',
      'avv_m_vpn_on_s':'«Data flow interrupted», when the block starts',
      'avv_m_vpn_off':'Data restored',
      'avv_m_vpn_off_s':'«Data flow restored», when the block ends',
      'avv_m_ready':  'Arrival',
      'avv_m_ready_s':'«If you have arrived, tap End drive», when the car has been stopped for a few minutes',
      'avv_m_batt_r': 'Battery low',
      'avv_m_batt_r_s':'At 20%: Φάρος stays on while saving energy',
      'avv_m_caldo_r':'Phone warm',
      'avv_m_caldo_r_s':'Φάρος stays on while saving energy',
      'avv_m_batt_f': 'Battery at minimum',
      'avv_m_batt_f_s':'At 10%: auto-start stops',
      'avv_m_caldo_f':'Phone too hot',
      'avv_m_caldo_f_s':'Auto-start stops until the phone cools down',
      'avv_m_spenti': 'Alerts set to «None»: all silent',
      'avv_m_nosuono':'In «Sounds» this message has no sound: only the notification remains',
      'avv_nota':     'Switching off an alert only removes the voice or sound: what Φάρος does does not change (for example the pause at minimum battery still happens). Written notifications and red alerts always remain. With the phone\'s «Do not disturb» on, and during a phone call, Φάρος stays silent.',
      'gst_t':        'Is the gesture clear to you?',
      'gst_mai':      'You have not paused the block yet.',
      'gst_ultimo':   'Last pause of the block (gesture or red bar): {D}.',
      'gst_come':     'It is meant for emergencies and the log records every use. With the block on: grip the phone and shake it hard back and forth, twisting your wrist, for 2–3 seconds. A vibration confirms; the block stops for 15 minutes.',
      'gst_si':       'Yes, it is clear',
      'gst_rivedi':   'Not yet: open the manual',
      'avv_blocc_t':  'The phone does not let Φάρος restart',
      'avv_blocc_b':  'Measured: after the last time the phone was switched on ({D}) Android did not restart Φάρος. Until this is fixed, after every restart Φάρος stays off until you open the app.',
      'avv_ancora_b': 'Measured: even after the fix, at the last switch-on ({D}) Android did not restart Φάρος. Let us try the next page.',
      'avv_pagina':   'Tap «Fix»: the page «{P}» opens. There, allow Φάρος to start by itself (or remove restrictions). The check happens by itself the next time the phone is switched on.',
      'avv_sistema':  'Fix',
      'avv_aperta':   'Opened: {P}. Allow Φάρος to start by itself, then come back. The check happens the next time the phone is switched on.',
      'avv_nonaperta':'This page does not open on this phone. Look in the phone settings for «autostart» or «battery» for Φάρος.',
      'avv_risolto_t':'Start-up fixed',
      'avv_risolto_b':'Verified: at the last switch-on Android restarted Φάρος by itself.',
      'avv_manuale_t':'On this phone Φάρος does not restart by itself',
      'avv_manuale_b':'Measured over {N} switch-ons in a row: Android does not restart Φάρος by itself, not even with the periodic check. It depends on this phone\'s settings. After every switch-off or restart open Φάρος by hand: until you do, it stays off.',
      'sal_t_ko':     'Φάρος cannot start',
      'sal_t_rischio':'Φάρος may start late',
      'sal_t_incerta':'I cannot check everything',
      'sal_incerta_b':'Android does not let me read these items: I cannot tell you everything is fine.',
      'sal_nonserve': 'No mobile network is active right now: Φάρος is not needed at the moment. This is only information: nothing changes.',
      'sal_fix':      'Fix',
      'sal_posizione':'Precise location',
      'sal_posizione_sempre':'Location "always"',
      'sal_gps':      'GPS on',
      'sal_vpn':      'VPN permission',
      'sal_sentinella':'Automatic listening',
      'sal_notifiche':'Notifications',
      'sal_batteria': 'Unrestricted battery',
      'sal_risparmio':'Battery saver off',
      'sal_ripartenza':'Restart after switch-off',
      'sal_attivita': 'Physical activity',

      'st_tit_ko':     'Φάρος cannot start',
      'st_tit_rischio':'Φάρος may start late',
      'st_tit_info':   'Φάρος status',
      'st_tit_avvio':  'After switching the phone on, open Φάρος',
      'st_gps_t':      'Location off',
      'st_gps_f':      'Φάρος recognises driving with GPS: with location off, Φάρος cannot start.',
      'st_gps_b':      'Turn on location',
      'st_vpn_t':      'VPN permission missing',
      'st_vpn_f':      'Without this permission Φάρος cannot block data while you drive.',
      'st_vpn_b':      'Grant permission',
      'st_vpn_dopo':   'Another VPN is on: so as not to turn it off, Φάρος will ask for permission while you drive.',
      'st_vpn_sicura': 'Φάρος\'s VPN does not read your data: it works only on the phone and stops data without reading, recording or sending it to anyone.',
      'st_altra_vpn_t':'Another VPN is active',
      'st_altra_vpn_f':'Android allows only one VPN at a time: with another VPN on, Φάρος cannot block data. Turn it off before driving.',
      'st_altra_vpn_b':'Open VPN settings',
      'st_posizione_t':'Precise location off',
      'st_posizione_f':'With approximate location Φάρος cannot measure speed, so it cannot start.',
      'st_posizione_b':'Turn on precise location',
      'st_posizione_sempre_t':'Location not allowed "all the time"',
      'st_posizione_sempre_f':'Without "Allow all the time" Φάρος cannot see driving with the screen off, so it cannot start by itself.',
      'st_posizione_sempre_b':'Choose "Allow all the time"',
      'st_sentinella_t':'Automatic listening stopped',
      'st_sentinella_f':'Φάρος is not listening: it will not start by itself on your next trip.',
      'st_sentinella_b':'Turn listening back on',
      'st_risparmio_gps_t':'Battery saver turns GPS off',
      'st_risparmio_gps_f':'With battery saver on, Android turns GPS off when the screen is off: Φάρος cannot start.',
      'st_risparmio_t':'Phone battery saver on',
      'st_risparmio_f':'Φάρος works, but the phone may slow it down: it may start late.',
      'st_risparmio_b':'Open battery saver',
      'st_batteria_t': 'Battery restricted',
      'st_batteria_f': 'Android may stop Φάρος to save battery: it may start late or not start.',
      'st_batteria_b': 'Remove restrictions',
      'st_notifiche_t':'Notifications off',
      'st_notifiche_f':'Φάρος cannot warn you if something stops working.',
      'st_notifiche_b':'Turn on notifications',
      'st_attivita_t': 'Physical activity not allowed',
      'st_attivita_f': 'Optional: the steps detected by Android are one more witness for learning. Without it, Φάρος works just the same.',
      'st_attivita_b': 'Allow',
      'st_ripartenza_t':'Φάρος does not restart by itself after switch-off',
      'st_ripartenza_f':'At the last phone switch-on Android did not restart Φάρος: until you open the app Φάρος stays off.',
      'st_ripartenza_b':'Allow automatic start',
      'st_inverifica': 'Being checked: at the next phone switch-on Φάρος checks by itself whether it restarts.',
      'st_riapri':     'Open the page again',
      'st_nonserve':   'No network active (neither mobile data nor Wi-Fi): right now Φάρος has nothing to block. This is only information.',
      'rt_stanotte':   'Last night at {H}',
      'rt_oggi':       'Today at {H}',
      'rt_ieri':       'Yesterday at {H}',
      'rt_giorno':     'On {D} at {H}',
      'rt_int_b2':     '{Q} automatic listening stopped for {T}. Cause: {C}.',
      'rt_c_android':  'Android restarted by itself (the phone stayed on); Φάρος restarted by itself',
      'rt_batt':       'Φάρος\'s battery is restricted: Android may stop it again.',
      'reset2_title':  'Delete the trip history?',
      'reset2_body':   'All recorded trips will be permanently deleted. This cannot be undone.',
      'reset2_export': 'Export first',
      'reset3_title':  'Delete the monthly summary too?',
      'reset3_body':   'The monthly summary keeps, for each month, the number of trips, the kilometres driven and the maximum speed. If you keep it, the history of past months stays available.',
      'reset3_keep':   'Keep',
      'reset3_del':    'Delete',
      'exp_tile':      'Export trips (PDF)',
      'exp_tile_sub':  'Times, duration, km and estimated maximum speed. No location.',
      'exp_title':     'Which period to export?',
      'exp_mese':      'Last month',
      'exp_3mesi':     'Last 3 months',
      'exp_anno':      'Last year',
      'exp_tutto':     'All',
      'exp_scegli':    'From… to…',
      'exp_err':       'The PDF could not be created.',
      'exp_da':        'From which month?',
      'exp_a':         'Up to which month?',
      'rt_dal_al':    '(from {A} to {B})',
      'set_cammino':  'Walks',
      'set_cammino_sub':'Walks recognised today',
      'legal_title':  'Before you start',
      'legal_intro':  'Φάρος is an aid against distraction while driving, and it works only with your awareness. Read and confirm these five points:',
      'legal_p1':     'Φάρος is an AID tool against distraction, not a certified safety device.',
      'legal_p2':     'The driver remains the SOLE person responsible for driving and complying with traffic laws.',
      'legal_p3':     'The app may malfunction, fail to activate or deactivate unexpectedly. Never rely on it exclusively.',
      'legal_p4':     'Speeds, distances and durations shown are indicative ESTIMATES, with no certifying value.',
      'legal_p5':     'Use is at your own exclusive risk. The software is provided «as is», without warranties (GPL-3.0 license).',
      'legal_footer': 'By tapping «I accept» you declare that you have read and understood these points.',
      'avvio_rifiutato':'Φάρος could not start. Look at the notice at the top of the page: it says what is missing.',
      'legal_scorri': 'Scroll to the end to be able to accept',
      'legal_completo':'Read the full text',
      'legal_rev':    'Legal text rev. {R} · Φάρος {V}',
      'legal_nuovo':  'The text has changed since last time: read it again and confirm it.',
      'legal_accept': 'I accept and continue',
      'legal_refuse': 'I do not accept',
      'why_title':    'We understand your caution',
      'why_body':     'This acceptance serves to clarify one simple thing: Φάρος is an aid, not a substitute for your attention while driving.\n\nNo app can guarantee safety in your place: the responsibility to drive carefully always remains yours, as it should be.\n\nWithout this shared awareness, Φάρος cannot accompany you.',
      'why_accept':   'I understand, back to the text',
      'why_exit':     'Exit',
      'perm_loc_guide':'When Android asks, choose «Allow all the time». If you only see «While using the app», tap it and then, in the settings that open, select «Allow all the time»: without it, Φάρος stops when the screen is off.',
      'perm_partial_t':'Incomplete permission',
      'perm_partial_b':'Something is missing: until everything is green Φάρος cannot work as it should. You can fix it now from settings, or later: the «Φάρος status» card at the top of the main screen takes you to the right place, one item at a time.',
      'perm_open_set':'Open settings',
      'perm_later':   'Later',
      'loc_limited':  'For Φάρος to work even with the phone in your pocket, a small adjustment is needed. Tap here, I\'ll guide you.',
      'gps_off':      'GPS is off: Φάρος cannot work. Tap to turn it on.',
      'share_t':      'Share Φάρος',
      'share_msg':    'I recommend Φάρος (Pharos): while you drive it blocks social media and phone distractions, on its own. It is free, has no ads and does not collect your data:',
      'no_conn':      'No active connection. Nothing to silence.',
      'home_farewell':'For you and those you love, start Φάρος on your next journey. Always.',

      'auto_sec':      'AUTO-START',
      'auto_toggle':   'Auto-start',
      'auto_sub':      'Φάρος recognises the start of the journey by itself. Uses very little battery.',
      'auto_on':       'Active',
      'auto_on_sub':   'Φάρος is listening. You don\'t need to remember to open it.',
      'auto_ko':       'Auto-start has problems',
      'auto_ko_sub':   'The system or another app stopped Φάρος on this phone. Reopen it: it restarts by itself. If this happens often, check the phone\'s battery settings.',
      'auto_batt':     'Auto-start stopped — battery at minimum',
      'auto_risp_batt':'Φάρος active — power saving (low battery)',
      'auto_risp_temp':'Φάρος active — power saving (phone warm)',
      'auto_risp_sub': 'Φάρος stays on, but checks less often.',
      'auto_temp':     'Auto-start stopped — phone too hot',

      'auto_driving':  'Φάρος active now',
      'auto_driving_sub': 'You are on a journey: automatic listening resumes by itself when the drive ends.',
      'auto_test_btn': 'Test auto-start',
      'auto_test_sub': 'Check that it works on this phone',
      'auto_t_ok':     'All good',
      'auto_t_ok_sub': 'Auto-start is on and working on this phone. Φάρος will recognise the start of your journey by itself.',
      'auto_t_ko':     'Something to fix',
      'auto_t_off':    'Auto-start is not active: reopen Φάρος to reactivate it.',
      'auto_t_gps':    'Your phone GPS is off: Φάρος cannot measure speed, so it cannot work in any mode.',
      'auto_hibern_title': 'App may be paused by Android',
      'auto_t_hibern': 'Android may pause Φάρος and revoke its permissions for being "unused". Φάρος works without being opened, so it looks unused: turn this option off in the app settings.',
      'auto_t_accel':  'This phone lacks the motion sensor required: auto-start cannot work here.',
      'auto_t_loc':    'The «Allow all the time» location permission is missing: without it, Φάρος cannot recognise the journey with the screen off.',
      'auto_t_batt':   'Φάρος is not excluded from battery saving: the phone may close it while it is listening.',
      'auto_t_dead':   'The service is not running: the system closed it. Reopen Φάρος: it restarts by itself.',

      'rt_int_b':      'Automatic listening was interrupted for {T}. Cause: {C}.',
      'rt_da_ignoto':  'an unknown time',
      'rt_c_reboot':   'phone restart',
      'rt_reboot':     'Last sign of life from Φάρος: {Q}; right after that the phone switched off or restarted. {R} it was switched back on and {S}. With the phone off Φάρος cannot work.',
      'rt_reboot_lungo':'Last sign of life from Φάρος: {Q}. {R} the phone was switched back on and {S}. In between Φάρος was not running: the phone was off, or Android had stopped it earlier.',
      'rt_reboot_sola':'Φάρος restarted by itself',
      'rt_reboot_app': 'Φάρος restarted when you opened the app',
      'rt_reboot_nd':  'Φάρος restarted',
      'rt_c_crash':    'app error',
      'rt_c_mem':      'phone memory',
      'rt_c_user':     'app closed',
      'rt_c_termina':  'you had stopped it',
      'rt_c_sys':      'closed by the system',
      'rt_c_upd':      'app update',
      'rt_c_nd':       'cannot be determined',
      'rt_ok':         'Got it',
      'perm_missing':  'Some consents are missing: without them Φάρος may not start. Tap here to complete them.',
      'locguide_title':'No problem — just three steps',
      'locguide_intro':'For Φάρος to work even when the phone is in your pocket or the screen is off, Φάρος needs location to be always available. It is simple:',
      'locguide_s1':  'Tap the button below: the Android page will open.',
      'locguide_s2':  'Tap «Permissions», then «Location».',
      'locguide_s3':  'Choose «Allow all the time».',
      'locguide_note':'That is all. No data leaves your phone: location is used only to sense when you are driving.',
      'locguide_btn': 'Open settings',
      'locguide_close':'Got it',
      'thanks_title': 'Thanks to…',
      'thanks_body':  'To Enzo, who believed in me first and travelled with Φάρος.\n\nAnd above all to my family, for the time I took from them: every line of this code is a little bit yours too.',
      'closing_in':   'Φάρος will close in',
      'emergency':    'RESTORE DATA',
      'emergency_hint':'Slide right to get your data back: the block stops for 15 minutes',
      'emergency_done':'Data restored. In 15 minutes automatic listening restarts by itself.',
      'perm_title':   'Required permissions',
      'perm_intro':   'To work while you drive Φάρος needs a few permissions. Here is what each one is for:',
      'perm_loc':     'Location (always)',
      'perm_loc_d':   'To detect speed even with the screen off or the app in background. Choose "Allow all the time".',
      'perm_vpn':     'VPN connection',
      'perm_vpn_d':   'To block mobile data while driving. The VPN is local and sends nothing to anyone.',
      'perm_notif':   'Notifications',
      'perm_battery': 'Disable battery optimization',
      'perm_battery_d':'Some phones kill background apps. This permission prevents Φάρος from closing by itself while driving.',
      'perm_grant':   'Grant permissions',
      'perm_skip':    'Later',
      'btn_end':      'End drive',
      'btn_sessions': "Today's trips",
      'btn_sessions_hide': 'Hide trips',
      'sess_empty':   'No trips recorded today',
      'sess_min':     'min',
      'sess_km':      'km',
      'sess_dur':     'Duration',
      'sess_max':     'max',
      'sess_avg':     'avg',
      'prova_sec':    'TESTING',
      'prova_gps':    'Simulate GPS failure',
      'prova_gps_sub':'Discards GPS data even when location is on: use it to check whether Φάρος copes with sensors alone. Keep it off in normal use.',
      'prova_gps_on': 'GPS-free test ACTIVE — trips will have no distance or speed, and driving detection is less precise.',
      'spento_da':    'Φάρος was off for about {T}. Your phone shut down background monitoring: Φάρος was not active during that time.',
      'week_sess':    'trips this week',
      'week_km':      'km driven',
      'week_h':       'hours driving',
      'reset_title':  'Delete all trips?',
      'reset_body':   'This action cannot be undone.',
      'reset_btn':    'Delete',
      'reset_cancel': 'Cancel',
      'last_reset':   'Last reset',
      'never':        'never',
      'onb_skip': 'Skip', 'onb_next': 'Next', 'onb_start': 'Get Started',
      'ob1_t': 'Welcome to Φάρος',
      'ob1_d': 'Your digital lighthouse against distraction while driving.',
      'ob2_t': 'GPS and sensors',
      'ob2_d': 'Φάρος recognises driving using the phone\'s GPS and motion sensors. Every phone is different: sensors, GPS and power saving can delay or prevent recognition. That is why Φάρος is an aid, not a guarantee.',
      'ob3_t': 'Real data block',
      'ob3_d': 'While driving, Φάρος blocks the data traffic of other apps. Navigation and music apps (Google Maps, Waze, Spotify and others) keep working.',
      'ob4_t': 'Stop, then End drive',
      'ob4_d': 'The block stays active at red lights. After a few minutes of being stationary, the "End drive" button appears — you decide when to unlock.',
      'ob_gesto_t': 'The emergency gesture',
      'ob_gesto_d': 'The emergency gesture suspends the block for 15 minutes. It is meant for emergencies. The log records every use.\n\nHow: with the block on, grip the phone and shake it hard back and forth, twisting your wrist, for 2–3 seconds. A vibration confirms; after 15 minutes listening restarts by itself.',
      'ob5_t': 'Read the instructions',
      'ob5_d': 'Before setting off, we recommend reading the user manual: you will find it in Settings. It explains every feature in a few minutes.',
      'set_t':         'Settings',
      'set_personal':  'PERSONAL',
      'set_name':      'Your name',
      'set_name_hint': 'What should we call you?',
      'set_lang':      'Language',
      'set_appear':    'APPEARANCE',
      'set_dark':      'Dark mode',
      'set_drive':     'BLOCK',
      'set_thresh':    'Activation speed',
      'set_thresh_sub':'Speed above which data block starts',
      'set_unlock':    'Unlock time',
      'set_unlock_sub':'Minutes stopped before "End drive" appears',
      'set_lock_set':  'Lock settings while driving',
      'set_lock_sub':  'Cannot be changed above speed threshold',
      'set_locked_msg':'Settings locked — speed above threshold',
      'set_data':      'DATA',
      'set_reset_all': 'Delete all trips',
      'fase_a_titolo': 'Learning',
      'fase_a_sub': 'How your phone moves in the car · tap for details',
      'fase_a_immaturo': 'Model learning',
      'fase_a_parziale': 'Model learning',
      'fase_a_maturo': 'Model MATURE',
      'fase_a_famiglie': 'families decide',
      'fase_a_mai_salvato': 'No data saved yet',
      'fase_a_salvato_il': 'Last saved',
      'grp_protezione': 'Block',
      'grp_avvisi':     'Alerts and voice',
      'grp_tragitti':   'Trips',
      'grp_telefono':   'Experience',
      'grp_aspetto':    'Look and language',
      'grp_leggere':    'To read',
      'grp_progetto':   'The Φάρος project',
      'share_sub':      'A QR code to scan, or the link to send',
      'share_qr_sub':   'Point the camera at the code: the Φάρος page on Google Play opens.',
      'share_invia':    'Send the link',
      'share_dopo':     'The code leads to the Google Play page: it works once Φάρος is published.',
      'pro_t':          'Φάρος for companies and organisations?',
      'pro_sub':        'We are considering a version designed for fleets, driving schools and other organisations. Would you be interested?',
      'pro_btn':        'Let us know →',
      'pro_oggetto':    'Interest in Φάρος for organisations',
      'lic_testo':      'Φάρος is free software: the source code is public and anyone can read and check it.\n\nΦάρος also uses free libraries by other authors, each with its own licence (among them, the QR code drawing).',
      'lic_apri':       'Open the code',
      'chiudi':         'Close',

      'h_rt_tit':       'Listening interrupted',
      'h_auto_t':       'Automatic mode active',
      'h_auto_s':       'Φάρος starts by itself when you drive.',
      'h_ferma_t':      'Automatic listening stopped',
      'h_ferma_s':      'Φάρος does not start by itself: tap «Start Φάρος now».',
      'h_pausa_s':      'Then it restarts by itself.',
      'h_pronta_t':     'Φάρος ready',
      'h_pronta_s':     'It switches on as soon as you exceed {S} km/h.',
      'h_attiva_t':     'Φάρος active',
      'h_vel_nd':       'speed not available',
      'h_tragitti':     'Your trips',
      'h_info_auto':    'Φάρος listens to the phone sensors even with the app closed. When the movement looks like a vehicle it switches the GPS on for a few seconds: if you exceed your speed threshold, it blocks social media data.',
      'h_info_guida':   'Social media data is blocked; navigation, music and phone calls stay free. To get your data back at once, drag the red bar at the bottom: the block stops for 15 minutes, then automatic listening restarts by itself.',
      'versione_prova': 'test',
      'tr_viaggi':      'trips',
      'tr_km':          'km',
      'tr_ore':         'hours driving',
      'tr_vuoto':       'No trips in this period.',
      'tr_riassunti':   'Summarised months',
      'tr_riassunti_i': 'The phone keeps the details of the last 500 trips. Older ones, and those deleted choosing «Keep», remain only in the totals of each month: number of trips, kilometres and estimated maximum speed. Hours are not there, because the summary does not keep them.',
      'tr_mese_riga':   '{N} trips · {K} km · max {M} km/h',

      'h_avvio':        'Auto-start',
      'h_prova':        'Test',
      'g_soglia':       'Threshold (km/h)',
      'g_fine':         'End drive after',
      'g_blocco':       'Lock while driving',
      'g_ia':           'AI assistants',
      'g_modo':         'Mode',
      'g_quali':        'Choose the alerts',
      'pro_nessuna_posta': 'I cannot find a mail app on this phone. Write to this address, even from a computer:',
      'pro_copia':      'Copy the address',
      'pro_copiato':    'Address copied',
      'sost_t':         'Support Φάρος',
      'sost_titolo':    'One glance less at the phone, one more at the road.',
      'sost_testo':     'Φάρος is an aid against distraction while driving: free, without advertising, and everything it learns stays on your phone. Behind it are months of road tests and carefully done work. If you find it useful and would like to, you can buy a coffee. Φάρος stays free for everyone, always.',
      'sost_btn':       'Buy a coffee',
      'sost_nota':      'Ko-fi opens. No obligation, nothing in return: just a thank you.',
      'esp_usa':        'Used by Φάρος today',
      'esp_conflitto':  'The new criterion says it does not tell them apart here; Φάρος still uses it',
      'esp_altre':      'Not needed here',
      'esp_altre_i':    'These measures have enough data, but on this phone, with this holder and in the conditions observed so far, they do not tell the car apart from the rest. The others decide. They are re-checked on every trip.',
      'esp_fase_a':     'Check in progress',
      'esp_fase_a_i':   'Since 3.8.3 Φάρος checks every measure with a new, stricter criterion: it counts the truly independent trips and how much they vary from one trip to another, not just the number of windows. The status of each row is the new criterion\'s. Until the new criterion has enough data, Φάρος keeps using the previous one: the line «Used by Φάρος today» says which measure it is using now. You do not need to do anything.',
      'g_imparato':     'What it has learned',
      'g_maturo':       'Mature',
      'g_impara':       'Learning',
      'g_nota_avvisi':  'Turning an alert off',
      'set_about':     'ABOUT',
      'set_log':       'Send report',
      'rap_t':         'Send the technical log',
      'rap_testo':     'It contains only technical data from the phone and its sensors: no locations, names or app content. It is used to fix problems in Φάρος and is deleted within 30 days. By sending it, you agree to this use.',
      'rap_invia':     'Send',
      'set_log_sub':   'The technical log, to understand problems. No location: it contains trip times and km.',
      'log_empty':     'The log is still empty.',
      'log_subject':   'Φάρος — technical log',
      'log_lines':     'lines',
      'set_version':   'Version',
      'set_dev':       'Developed by',
      'set_privacy':   'Privacy',
      'set_manual':    'User manual',
      'set_philosophy':'The philosophy of Φάρος',
      'set_disclaimer':'Legal notes',
      'set_rate':      'Rate on Google Play',
      'set_onb':       'View the introduction again',
      'donate_sec':    '♥  THE PROJECT IS US',
      'donate_l2':     'No advertising',
      'donate_gh':     'Source code and license',
      'priv_text':     'All data stays exclusively on the device. No account required, no server, no data transmitted. Network traffic blocked by the VPN is not read, recorded or analyzed.',
    },
  };
}

class AppSettings {
  static SharedPreferences? _p;
  static Future<void> init() async { _p = await SharedPreferences.getInstance(); L.setLang(language); }

  static String get language      => _p?.getString('language') ?? 'it';
  static String get userName      => _p?.getString('userName') ?? '';
  static bool   get darkMode      => _p?.getBool('darkMode') ?? false;
  static bool   get onbDone       => _p?.getBool('onbDone') ?? false;
  static int    get threshold {
    final v = _p?.getInt('threshold') ?? 10;
    return v < 10 ? 10 : v;
  }
  static bool   get voiceEnabled  => _p?.getBool('voiceEnabled') ?? true;

  static String get avvisi {
    final a = _p?.getString('avvisi');
    if (a == 'voce' || a == 'suoni' || a == 'nessuno') return a!;
    return voiceEnabled ? 'voce' : 'nessuno';
  }

  static int    get gestoRifMs    => _p?.getInt('gestoRifMs') ?? 0;
  static int    get gestoIntGg    => (_p?.getInt('gestoIntGg') ?? 30).clamp(30, 120);

  static bool   get assistentiIA  => _p?.getBool('assistentiIA') ?? true;
  static bool   get langChosen    => _p?.getBool('langChosen') ?? false;

  static bool   get legalAccepted => (_p?.getInt('legalRev') ?? 0) >= kLegaleRev;

  static bool   get legalAcceptedPrima => !legalAccepted && ((_p?.getBool('legalAccepted') ?? false) || (_p?.getInt('legalRev') ?? 0) > 0);

  static int    get voiceRate     => (_p?.getInt('voiceRate') ?? 100).clamp(80, 120);
  static int    get unlockMinutes => _p?.getInt('unlockMinutes') ?? 5;
  static bool   get lockSettings  => _p?.getBool('lockSettings') ?? true;
  static String get lastReset     => _p?.getString('lastReset') ?? '';

  static bool   get autoStartEnabled => _p?.getBool('autoStartEnabled') ?? false;

  static Future<void> setLanguage(String v)     async {
    await _p?.setString('language', v); L.setLang(v);
    await DriveChannel.linguaCambiata();
  }
  static Future<void> setUserName(String v)     async { await _p?.setString('userName', v); }
  static Future<void> setDarkMode(bool v)       async { await _p?.setBool('darkMode', v); }
  static Future<void> setOnbDone()              async { await _p?.setBool('onbDone', true); }
  static Future<void> setThreshold(int v)       async { await _p?.setInt('threshold', v); }
  static Future<void> setVoiceEnabled(bool v)   async { await _p?.setBool('voiceEnabled', v); }
  static Future<void> setAvvisi(String v)       async {
    await _p?.setString('avvisi', v);
    await _p?.setBool('voiceEnabled', v == 'voce');
  }
  static Future<void> setGesto(int rifMs, int intGg) async {
    await _p?.setInt('gestoRifMs', rifMs);
    await _p?.setInt('gestoIntGg', intGg.clamp(30, 120));
  }
  static Future<void> setAssistentiIA(bool v)   async { await _p?.setBool('assistentiIA', v); }
  static Future<void> setLangChosen()           async { await _p?.setBool('langChosen', true); }

  static Future<void> reload()                  async { await _p?.reload(); }
  static Future<void> setLegalAccepted()        async {
    await _p?.setBool('legalAccepted', true);
    await _p?.setString('legalAcceptedDate', DateTime.now().toIso8601String());

    await _p?.setString('legalAcceptedVersion', kVersion);
    await _p?.setInt('legalRev', kLegaleRev);
    await DriveChannel.legaleAccettato();
  }
  static Future<void> setVoiceRate(int v)       async { await _p?.setInt('voiceRate', v.clamp(80, 120)); }

  static int    get suoniVol      => (_p?.getInt('suoniVol') ?? 100).clamp(10, 100);
  static Future<void> setSuoniVol(int v)        async { await _p?.setInt('suoniVol', v.clamp(10, 100)); }

  static bool voceAttiva(String chiave) => _p?.getBool('voce_$chiave') ?? true;
  static Future<void> setVoceAttiva(String chiave, bool v) async { await _p?.setBool('voce_$chiave', v); }
  static Future<void> setUnlockMinutes(int v)   async { await _p?.setInt('unlockMinutes', v); }
  static Future<void> setLockSettings(bool v)   async { await _p?.setBool('lockSettings', v); }
  static Future<void> setLastReset(String v)    async { await _p?.setString('lastReset', v); }
  static Future<void> setAutoStartEnabled(bool v) async { await _p?.setBool('autoStartEnabled', v); }

  static List<Map> getSessions() {
    final json = _p?.getString('sessions') ?? '[]';
    try { return (jsonDecode(json) as List).cast<Map>(); } catch (_) { return []; }
  }

  static Map<String, dynamic> getMensili() {
    final json = _p?.getString('sessionsMensili') ?? '{}';
    try { final m = jsonDecode(json); return m is Map ? Map<String, dynamic>.from(m) : <String, dynamic>{}; }
    catch (_) { return <String, dynamic>{}; }
  }
  static Future<void> clearSessions() async {
    await _p?.remove('sessions');
    final now = DateTime.now();
    await setLastReset('${now.day.toString().padLeft(2,"0")}/${now.month.toString().padLeft(2,"0")}/${now.year}');
  }
}

class AppState extends ChangeNotifier {
  String get language  => AppSettings.language;
  String get userName  => AppSettings.userName;
  bool   get darkMode  => AppSettings.darkMode;
  bool   get onbDone   => AppSettings.onbDone;

  String driveState  = 'IDLE';
  double speed       = 0;
  bool   speedIncerta = false;
  double avgSpeed    = 0;
  int    startMs     = 0;
  double sessionKm   = 0;
  bool   vpnActive   = false;
  bool   svcRunning  = false;
  bool   gpsLost     = false;
  bool   hadFix      = false;
  bool   gpsEnabled  = true;
  int    closingInMs = -1;
  int    pausaFinoMs = 0;
  bool   ascolto     = false;
  int    gestoUltimoMs = 0;
  bool   statoLetto  = false;

  bool get isDriving  => driveState == 'DRIVING';
  bool get isSlowing  => driveState == 'SLOWING';
  bool get isReady    => driveState == 'READY';
  bool get isProtected=> vpnActive;

  void updateDriveState(Map s) {
    driveState  = s['state']    as String? ?? 'IDLE';
    speed       = (s['speed']   as num?)?.toDouble() ?? 0;
    speedIncerta = s['speedIncerta'] as bool? ?? false;
    avgSpeed    = (s['avgSpeed']as num?)?.toDouble() ?? 0;
    startMs     = (s['startMs'] as num?)?.toInt() ?? 0;
    sessionKm   = (s['km']      as num?)?.toDouble() ?? 0;
    vpnActive   = s['vpn']      as bool? ?? false;
    svcRunning  = s['running']  as bool? ?? false;
    gpsLost     = s['gpsLost']  as bool? ?? false;
    hadFix      = s['hadFix']   as bool? ?? false;
    gpsEnabled  = s['gpsEnabled'] as bool? ?? true;
    closingInMs = (s['closingInMs'] as num?)?.toInt() ?? -1;
    pausaFinoMs = (s['pausaFinoMs'] as num?)?.toInt() ?? 0;
    ascolto     = s['ascolto'] as bool? ?? false;
    gestoUltimoMs = (s['gestoUltimoMs'] as num?)?.toInt() ?? 0;
    statoLetto  = true;
    notifyListeners();
  }

  Future<void> setLanguage(String v) async { await AppSettings.setLanguage(v); notifyListeners(); }
  Future<void> setUserName(String v) async { await AppSettings.setUserName(v); notifyListeners(); }
  Future<void> setDarkMode(bool v)   async { await AppSettings.setDarkMode(v); notifyListeners(); }
  void notify() => notifyListeners();
}

late AppState appState;

class DriveChannel {
  static const _ch = MethodChannel('com.example.sereno/drive');

  static Future<bool> prepareVpn()  async {
    if (kIsWeb) return true;
    try { return await _ch.invokeMethod('prepareVpn') ?? false; } catch (_) { return false; }
  }

  static Future<bool> start()   async {
    if (kIsWeb) return true;
    try { return (await _ch.invokeMethod('start')) != false; } catch(_) { return false; }
  }
  static Future<void> stop()    async { if (!kIsWeb) try { await _ch.invokeMethod('stop'); } catch(_) {} }

  static Future<void> stopBarra() async { if (!kIsWeb) try { await _ch.invokeMethod('stopBarra'); } catch(_) {} }

  static Future<void> terminaConfermato() async { if (!kIsWeb) try { await _ch.invokeMethod('terminaConfermato'); } catch(_) {} }
  static Future<void> arrived() async { if (!kIsWeb) try { await _ch.invokeMethod('arrived'); } catch(_) {} }

  static Future<void> riprendi() async { if (!kIsWeb) try { await _ch.invokeMethod('riprendi'); } catch(_) {} }
  static Future<void> openLocationSettings() async { if (!kIsWeb) try { await _ch.invokeMethod('openLocationSettings'); } catch(_) {} }
  static Future<void> testVoice(int rate) async {
    if (kIsWeb) return;
    try { await _ch.invokeMethod('testVoice', {'rate': rate, 'lang': AppSettings.language}); } catch(_) {}
  }

  static Future<void> testSuono(int vol, bool acceso) async {
    if (kIsWeb) return;
    try { await _ch.invokeMethod('testSuono', {'vol': vol, 'acceso': acceso}); } catch(_) {}
  }

  static Future<String> avvioCorreggi() async {
    if (kIsWeb) return '';
    try { return await _ch.invokeMethod<String>('avvioCorreggi') ?? ''; } catch (_) { return ''; }
  }
  static Future<void> avvioRisoltoVisto() async { if (!kIsWeb) try { await _ch.invokeMethod('avvioRisoltoVisto'); } catch(_) {} }

  static Future<void> avvioManualeVisto() async { if (!kIsWeb) try { await _ch.invokeMethod('avvioManualeVisto'); } catch(_) {} }

  static Future<bool> saluteApri(String id) async {
    if (kIsWeb) return false;
    try { return await _ch.invokeMethod<bool>('saluteApri', {'id': id}) ?? false; } catch (_) { return false; }
  }

  static Future<Map?> cammino() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMapMethod<String, dynamic>('cammino'); } catch (_) { return null; }
  }

  static Future<bool> provaPassoAvvia(int durataS, double kmh) async {
    if (kIsWeb) return false;
    try { return await _ch.invokeMethod<bool>('provaPassoAvvia', {'durataS': durataS, 'kmh': kmh}) ?? false; } catch (_) { return false; }
  }
  static Future<void> provaPassoFerma() async { if (!kIsWeb) try { await _ch.invokeMethod('provaPassoFerma'); } catch(_) {} }
  static Future<Map?> provaPassoStato() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMapMethod<String, dynamic>('provaPassoStato'); } catch (_) { return null; }
  }
  static Future<bool> provaPassoConteggio(int passi, double kmh) async {
    if (kIsWeb) return false;
    try { return await _ch.invokeMethod<bool>('provaPassoConteggio', {'passi': passi, 'kmh': kmh}) ?? false; } catch (_) { return false; }
  }
  static Future<void> chiediPermessoPassi() async { if (!kIsWeb) try { await _ch.invokeMethod('chiediPermessoPassi'); } catch(_) {} }
  static Future<void> linguaCambiata() async { if (!kIsWeb) try { await _ch.invokeMethod('linguaCambiata'); } catch(_) {} }
  static Future<Map?> getState()async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMethod<Map>('getState'); } catch (_) { return null; }
  }

  static Future<void> autoStart() async { if (!kIsWeb) try { await _ch.invokeMethod('autoStart'); } catch(_) {} }

  static Future<void> runtimeDiagnosiVista() async { if (!kIsWeb) try { await _ch.invokeMethod('runtimeDiagnosiVista'); } catch(_) {} }

  static Future<Map?> apprendimento() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMapMethod<String, dynamic>('apprendimento'); }
    catch (_) { return null; }
  }

  static Future<void> tachimetro(bool acceso) async {
    if (kIsWeb) return;
    try { await _ch.invokeMethod('tachimetro', {'acceso': acceso}); } catch (_) {}
  }
  static Future<Map?> tachimetroLettura() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMapMethod<String, dynamic>('tachimetroLettura'); } catch (_) { return null; }
  }
  static Future<Map?> faseAStato() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMapMethod<String, dynamic>('faseAStato'); }
    catch (_) { return null; }
  }
  static Future<void> autoStop()  async { if (!kIsWeb) try { await _ch.invokeMethod('autoStop');  } catch(_) {} }
  static Future<Map?> autoState() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMethod<Map>('autoState'); } catch (_) { return null; }
  }
  static Future<bool> batteryOptIgnored() async {
    if (kIsWeb) return true;
    try { return await _ch.invokeMethod('batteryOptIgnored') ?? false; } catch (_) { return false; }
  }

  static Future<bool?> versionePlay() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMethod<bool>('versionePlay'); } catch (_) { return null; }
  }

  static Future<Map?> buildCheck() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMethod<Map>('buildCheck'); } catch (_) { return null; }
  }

  static Future<Map?> autoTest() async {
    if (kIsWeb) return null;
    try { return await _ch.invokeMethod<Map>('autoTest'); } catch (_) { return null; }
  }

  static Future<String> logRead() async {
    if (kIsWeb) return '';
    try { return await _ch.invokeMethod<String>('logRead') ?? ''; } catch (_) { return ''; }
  }

  static Future<int> logSize() async {
    if (kIsWeb) return 0;
    try { return await _ch.invokeMethod<int>('logSize') ?? 0; } catch (_) { return 0; }
  }

  static Future<String> appBuild() async {
    if (kIsWeb) return '?';
    try { return await _ch.invokeMethod<String>('appBuild') ?? '?'; } catch (_) { return '?'; }
  }

  static Future<bool> shareLog(String text, String name, String subject) async {
    if (kIsWeb) return false;
    try {
      return await _ch.invokeMethod<bool>('shareLog',
          {'text': text, 'name': name, 'subject': subject}) ?? false;
    } catch (_) { return false; }
  }

  static Future<bool> shareBundle(String logText, String name, String subject) async {
    try {
      return await _ch.invokeMethod<bool>('shareBundle',
          {'text': logText, 'name': name, 'subject': subject}) ?? false;
    } catch (_) { return false; }
  }

  static Future<bool> azzeraTragitti(bool mantieni) async {
    if (kIsWeb) return false;
    try { return await _ch.invokeMethod<bool>('azzeraTragitti', {'mantieni': mantieni}) ?? false; } catch (_) { return false; }
  }

  static Future<bool> esportaTragitti(int daMs, int aMs) async {
    if (kIsWeb) return false;
    try { return await _ch.invokeMethod<bool>('esportaTragitti', {'daMs': daMs, 'aMs': aMs}) ?? false; } catch (_) { return false; }
  }

  static Future<void> legaleAccettato() async {
    if (kIsWeb) return;
    try { await _ch.invokeMethod('legaleAccettato', {'rev': kLegaleRev, 'versione': kVersion}); } catch (_) {}
  }

  static Future<void> logClear() async {
    if (kIsWeb) return;
    try { await _ch.invokeMethod('logClear'); } catch (_) {}
  }
}

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await AppSettings.init();
  appState = AppState();
  runApp(const PharosApp());
}

class PharosApp extends StatefulWidget {
  const PharosApp({super.key});
  @override State<PharosApp> createState() => _PharosAppState();
}
class _PharosAppState extends State<PharosApp> {
  @override void initState()  { super.initState(); appState.addListener(_r); }
  @override void dispose()    { appState.removeListener(_r); super.dispose(); }
  void _r() => setState(() {});

  ThemeData _theme(bool dark) => ThemeData(
    colorScheme: ColorScheme.fromSeed(seedColor: kEmerald, brightness: dark ? Brightness.dark : Brightness.light),
    useMaterial3: true,
    scaffoldBackgroundColor: dark ? const Color(0xFF0E1A14) : kPale,
    cardTheme: CardThemeData(elevation: 1, shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16))),
  );

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'Pharos', debugShowCheckedModeBanner: false,
    theme: _theme(appState.darkMode),

    builder: (context, child) {
      final mq = MediaQuery.of(context);
      return MediaQuery(
        data: mq.copyWith(textScaler: mq.textScaler.clamp(minScaleFactor: kScalaMin, maxScaleFactor: kScalaMax)),
        child: child ?? const SizedBox.shrink());
    },
    home: const SplashScreen(),
  );
}

class SplashScreen extends StatefulWidget {
  const SplashScreen({super.key});
  @override State<SplashScreen> createState() => _SplashState();
}
class _SplashState extends State<SplashScreen> with SingleTickerProviderStateMixin {
  late AnimationController _c;
  late Animation<double>   _f;
  @override
  void initState() {
    super.initState();
    _c = AnimationController(vsync: this, duration: const Duration(milliseconds: 900));
    _f = CurvedAnimation(parent: _c, curve: Curves.easeIn);
    _c.forward();
    Future.delayed(const Duration(milliseconds: 2000), () {
      if (!mounted) return;
      Navigator.pushReplacement(context, MaterialPageRoute(builder: (_) => _nextRoute()));
    });
  }
  @override void dispose() { _c.dispose(); super.dispose(); }

  static Widget _nextRoute() {
    if (!AppSettings.langChosen)    return const LanguageScreen();
    if (!AppSettings.legalAccepted) return const LegalScreen();
    if (!AppSettings.onbDone)       return const OnboardingScreen();
    return const MainScreen();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: kEmerald,
    body: FadeTransition(opacity: _f, child: Center(child: Column(mainAxisSize: MainAxisSize.min, children: [
      Container(width: 120, height: 120,
        decoration: BoxDecoration(color: Colors.white.withOpacity(0.12), shape: BoxShape.circle),
        child: const Center(child: Text('Φ', style: TextStyle(color: kGold, fontSize: 72, fontWeight: FontWeight.w300, height: 1.1)))),
      const SizedBox(height: 28),
      const Text('Φάρος', style: TextStyle(color: Colors.white, fontSize: 40, fontWeight: FontWeight.w300, letterSpacing: 3)),
      const SizedBox(height: 2),
      Text('PHAROS', style: TextStyle(color: Colors.white.withOpacity(0.65), fontSize: 14, letterSpacing: 6, fontWeight: FontWeight.w300)),
      const SizedBox(height: 8),
      Text('v$kVersion', style: TextStyle(color: Colors.white.withOpacity(0.4), fontSize: 12, letterSpacing: 1)),
    ]))),
  );
}

class LegalScreen extends StatefulWidget {
  const LegalScreen({super.key});
  @override State<LegalScreen> createState() => _LegalState();
}

class _LegalState extends State<LegalScreen> {
  final ScrollController _sc = ScrollController();
  bool _inFondo = false;

  @override
  void initState() {
    super.initState();
    _sc.addListener(_controlla);

    WidgetsBinding.instance.addPostFrameCallback((_) => _controlla());
  }

  void _controlla() {
    if (_inFondo || !_sc.hasClients) return;
    final pos = _sc.position;

    if (pos.maxScrollExtent <= 0 || pos.pixels >= pos.maxScrollExtent - 24) {
      if (mounted) setState(() => _inFondo = true);
    }
  }

  @override
  void dispose() { _sc.removeListener(_controlla); _sc.dispose(); super.dispose(); }

  void _accept(BuildContext context) async {
    await AppSettings.setLegalAccepted();
    if (!context.mounted) return;
    Navigator.pushReplacement(context, MaterialPageRoute(
      builder: (_) => AppSettings.onbDone ? const MainScreen() : const OnboardingScreen()));
  }

  Widget _point(IconData ic, String text) => Padding(
    padding: const EdgeInsets.only(bottom: 14),
    child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Icon(ic, color: kGold, size: 20),
      const SizedBox(width: 12),
      Expanded(child: Text(text, style: TextStyle(color: Colors.white.withOpacity(0.92), fontSize: 13.5, height: 1.45))),
    ]),
  );

  @override
  Widget build(BuildContext context) {

    final testoCambiato = AppSettings.legalAcceptedPrima;
    return Scaffold(
      backgroundColor: const Color(0xFF0B5033),
      body: SafeArea(child: Column(children: [
        Expanded(child: NotificationListener<ScrollMetricsNotification>(

          onNotification: (_) { _controlla(); return false; },
          child: SingleChildScrollView(
          controller: _sc,
          padding: const EdgeInsets.fromLTRB(28, 34, 28, 12),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            const Icon(Icons.shield_outlined, color: kGold, size: 40),
            const SizedBox(height: 14),
            Text(L.t('legal_title'), style: const TextStyle(color: Colors.white, fontSize: 24, fontWeight: FontWeight.bold)),
            if (testoCambiato) Padding(padding: const EdgeInsets.only(top: 8),
              child: Text(L.t('legal_nuovo'), style: const TextStyle(color: kGold, fontSize: 13.5, height: 1.4))),
            const SizedBox(height: 10),
            Text(L.t('legal_intro'), style: TextStyle(color: Colors.white.withOpacity(0.8), fontSize: 13.5, height: 1.5)),
            const SizedBox(height: 24),
            _point(Icons.handyman_outlined,   L.t('legal_p1')),
            _point(Icons.person_outline,      L.t('legal_p2')),
            _point(Icons.warning_amber_outlined, L.t('legal_p3')),
            _point(Icons.straighten_outlined, L.t('legal_p4')),
            _point(Icons.gavel_outlined,      L.t('legal_p5')),
            Align(alignment: Alignment.centerLeft, child: TextButton.icon(
              style: TextButton.styleFrom(foregroundColor: kGold, padding: EdgeInsets.zero),
              onPressed: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const DisclaimerScreen())),
              icon: const Icon(Icons.description_outlined, size: 18),
              label: Text(L.t('legal_completo'), style: const TextStyle(fontSize: 13)))),
            const SizedBox(height: 8),
            Text(L.t('legal_footer'), style: TextStyle(color: Colors.white.withOpacity(0.7), fontSize: 13.5, fontStyle: FontStyle.italic)),
            const SizedBox(height: 6),
            Text(L.t('legal_rev').replaceAll('{R}', kLegaleRevTesto).replaceAll('{V}', kVersion),
              style: TextStyle(color: Colors.white.withOpacity(0.4), fontSize: 10.5)),
          ]),
        ))),
        if (!_inFondo) Padding(padding: const EdgeInsets.only(bottom: 6),
          child: Text(L.t('legal_scorri'), style: TextStyle(color: Colors.white.withOpacity(0.8), fontSize: 14))),
        Padding(padding: const EdgeInsets.symmetric(horizontal: 28), child: SizedBox(width: double.infinity, child: ElevatedButton(
          style: ElevatedButton.styleFrom(backgroundColor: Colors.white, foregroundColor: kEmerald,
            disabledBackgroundColor: Colors.white.withOpacity(0.25), disabledForegroundColor: Colors.white.withOpacity(0.6),
            padding: const EdgeInsets.symmetric(vertical: 15), shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(30))),
          onPressed: _inFondo ? () => _accept(context) : null,
          child: Text(L.t('legal_accept'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold))))),
        TextButton(
          onPressed: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const LegalWhyScreen())),
          child: Text(L.t('legal_refuse'), style: TextStyle(color: Colors.white.withOpacity(0.6)))),
        const SizedBox(height: 14),
      ])),
    );
  }
}

class LegalWhyScreen extends StatelessWidget {
  const LegalWhyScreen({super.key});

  void _accept(BuildContext context) => Navigator.pop(context);

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFF073A24),
      body: SafeArea(child: Padding(padding: const EdgeInsets.fromLTRB(32, 0, 32, 20), child: Column(children: [
        Expanded(child: Center(child: SingleChildScrollView(child: Column(mainAxisSize: MainAxisSize.min, children: [
          const LighthouseIcon(size: 46),
          const SizedBox(height: 20),
          Text(L.t('why_title'), textAlign: TextAlign.center,
            style: const TextStyle(color: Colors.white, fontSize: 21, fontWeight: FontWeight.bold)),
          const SizedBox(height: 16),
          Text(L.t('why_body'), textAlign: TextAlign.center,
            style: TextStyle(color: Colors.white.withOpacity(0.85), fontSize: 14, height: 1.6)),
        ])))),
        SizedBox(width: double.infinity, child: ElevatedButton(
          style: ElevatedButton.styleFrom(backgroundColor: Colors.white, foregroundColor: kEmerald,
            padding: const EdgeInsets.symmetric(vertical: 15), shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(30))),
          onPressed: () => _accept(context),
          child: Text(L.t('why_accept'), style: const TextStyle(fontSize: 15, fontWeight: FontWeight.bold)))),
        TextButton(
          onPressed: () => SystemNavigator.pop(),
          child: Text(L.t('why_exit'), style: TextStyle(color: Colors.white.withOpacity(0.55)))),
      ]))),
    );
  }
}

class LanguageScreen extends StatefulWidget {
  const LanguageScreen({super.key});
  @override State<LanguageScreen> createState() => _LangState();
}
class _LangState extends State<LanguageScreen> {
  late String _sel;

  static const _langs = [
    ['it', '🇮🇹', 'Italiano',  ''],
    ['en', '🇬🇧', 'English',   ''],
    ['es', '🇪🇸', 'Español',   'pronto'],
    ['fr', '🇫🇷', 'Français',  'bientôt'],
    ['de', '🇩🇪', 'Deutsch',   'bald'],
  ];

  @override
  void initState() {
    super.initState();

    final sys = WidgetsBinding.instance.platformDispatcher.locale.languageCode;
    _sel = sys == 'it' ? 'it' : 'en';
  }

  void _continue() async {
    await AppSettings.setLanguage(_sel);
    await AppSettings.setLangChosen();
    if (!mounted) return;
    Navigator.pushReplacement(context, MaterialPageRoute(builder: (_) => const LegalScreen()));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: kEmerald,
      body: SafeArea(child: Column(children: [
        Expanded(child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(32, 40, 32, 16),
          child: Column(children: [
            const LighthouseIcon(size: 54),
            const SizedBox(height: 12),
            const Text('Φάρος', style: TextStyle(color: Colors.white, fontSize: 30, fontWeight: FontWeight.w300, letterSpacing: 3)),
            const SizedBox(height: 28),
            Text(_sel == 'it' ? 'Scegli la tua lingua' : 'Choose your language',
              style: const TextStyle(color: Colors.white, fontSize: 19, fontWeight: FontWeight.bold)),
            const SizedBox(height: 22),
            ..._langs.map((l) {
              final code = l[0], flag = l[1], name = l[2], soon = l[3];
              final active  = soon.isEmpty;
              final selected = _sel == code;
              return Padding(padding: const EdgeInsets.only(bottom: 10), child: Opacity(
                opacity: active ? 1.0 : 0.42,
                child: Material(color: selected ? Colors.white : Colors.white.withOpacity(0.10), borderRadius: BorderRadius.circular(14),
                  child: InkWell(borderRadius: BorderRadius.circular(14),
                    onTap: active ? () => setState(() => _sel = code) : null,
                    child: Padding(padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 13), child: Row(children: [
                      Text(flag, style: const TextStyle(fontSize: 24)),
                      const SizedBox(width: 14),
                      Text(name, style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600,
                        color: selected ? kEmerald : Colors.white)),
                      const Spacer(),
                      if (!active) Text(soon, style: TextStyle(fontSize: 11, fontStyle: FontStyle.italic, color: Colors.white.withOpacity(0.8)))
                      else if (selected) const Icon(Icons.check_circle, color: kEmerald, size: 20),
                    ])),
                  )),
              ));
            }),
          ]),
        )),
        Padding(padding: const EdgeInsets.symmetric(horizontal: 32), child: SizedBox(width: double.infinity, child: ElevatedButton(
          style: ElevatedButton.styleFrom(backgroundColor: Colors.white, foregroundColor: kEmerald,
            padding: const EdgeInsets.symmetric(vertical: 15), shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(30))),
          onPressed: _continue,
          child: Text(_sel == 'it' ? 'Continua' : 'Continue', style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold))))),
        const SizedBox(height: 26),
      ])),
    );
  }
}

class OnboardingScreen extends StatefulWidget {
  final bool fromSettings;
  const OnboardingScreen({super.key, this.fromSettings = false});
  @override State<OnboardingScreen> createState() => _OnbState();
}
class _OnbState extends State<OnboardingScreen> {
  final _pc = PageController(); int _page = 0;
  static const _slides = [
    _Slide('Φ',  null,               'ob1_t','ob1_d', kEmerald),
    _Slide(null, Icons.gps_fixed,    'ob2_t','ob2_d', Color(0xFF0D5C3C)),
    _Slide(null, Icons.shield,       'ob3_t','ob3_d', Color(0xFF0B5033)),
    _Slide(null, Icons.pan_tool_alt, 'ob4_t','ob4_d', Color(0xFF09432A)),
    _Slide(null, Icons.vibration,    'ob_gesto_t','ob_gesto_d', Color(0xFF083E27)),
    _Slide(null, Icons.menu_book,    'ob5_t','ob5_d', Color(0xFF073A24)),
  ];
  void _done() async {
    await AppSettings.setOnbDone();
    if (!mounted) return;
    if (widget.fromSettings) {

      Navigator.pop(context);
    } else {

      Navigator.pushReplacement(context, MaterialPageRoute(builder: (_) => const PermissionsScreen()));
    }
  }
  @override
  Widget build(BuildContext context) {
    final s = _slides[_page];
    return Scaffold(backgroundColor: s.bg, body: SafeArea(child: Column(children: [
      Align(alignment: Alignment.topRight,
        child: TextButton(onPressed: _done, child: Text(L.t('onb_skip'), style: TextStyle(color: Colors.white.withOpacity(0.7))))),
      Expanded(child: PageView.builder(controller: _pc, onPageChanged: (i) => setState(() => _page = i), itemCount: _slides.length, itemBuilder: (_, i) {
        final sl = _slides[i];
        return SingleChildScrollView(
          padding: const EdgeInsets.symmetric(horizontal: 36, vertical: 12),
          child: Column(mainAxisAlignment: MainAxisAlignment.center, children: [
            Container(width: 120, height: 120, decoration: BoxDecoration(color: Colors.white.withOpacity(0.12), shape: BoxShape.circle),
              child: Center(child: sl.phi != null
                ? Text(sl.phi!, style: const TextStyle(color: kGold, fontSize: 66, fontWeight: FontWeight.w300, height: 1.1))
                : Icon(sl.icon, size: 60, color: Colors.white))),
            const SizedBox(height: 32),
            Text(L.t(sl.tk), style: const TextStyle(color: Colors.white, fontSize: 24, fontWeight: FontWeight.bold), textAlign: TextAlign.center),
            const SizedBox(height: 14),
            Text(L.t(sl.dk), style: TextStyle(color: Colors.white.withOpacity(0.85), fontSize: 15, height: 1.5), textAlign: TextAlign.center),
          ]),
        );
      })),
      Row(mainAxisAlignment: MainAxisAlignment.center, children: List.generate(_slides.length, (i) => AnimatedContainer(
        duration: const Duration(milliseconds: 220), margin: const EdgeInsets.symmetric(horizontal: 4),
        width: _page == i ? 24 : 8, height: 8,
        decoration: BoxDecoration(color: _page == i ? Colors.white : Colors.white.withOpacity(0.35), borderRadius: BorderRadius.circular(4))))),
      const SizedBox(height: 22),
      Padding(padding: const EdgeInsets.symmetric(horizontal: 40), child: SizedBox(width: double.infinity, child: ElevatedButton(
        style: ElevatedButton.styleFrom(backgroundColor: Colors.white, foregroundColor: kEmerald, padding: const EdgeInsets.symmetric(vertical: 15), shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(30))),
        onPressed: () { if (_page < _slides.length-1) _pc.nextPage(duration: const Duration(milliseconds: 300), curve: Curves.easeInOut); else _done(); },
        child: Text(_page == _slides.length-1 ? L.t('onb_start') : L.t('onb_next'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold))))),
      const SizedBox(height: 28),
    ])));
  }
}
class _Slide {
  final String? phi; final IconData? icon; final String tk, dk; final Color bg;
  const _Slide(this.phi, this.icon, this.tk, this.dk, this.bg);
}

class PermissionsScreen extends StatefulWidget {
  const PermissionsScreen({super.key});
  @override State<PermissionsScreen> createState() => _PermState();
}
class _PermState extends State<PermissionsScreen> {
  bool _working = false;

  Future<void> _grantAll() async {
    setState(() => _working = true);
    if (!kIsWeb) {

      try { await Permission.location.request(); } catch (_) {}
      try { await Permission.locationAlways.request(); } catch (_) {}

      try { await Permission.notification.request(); } catch (_) {}

      try { await Permission.ignoreBatteryOptimizations.request(); } catch (_) {}

      bool vpnOk = false;
      try { vpnOk = await DriveChannel.prepareVpn(); } catch (_) {}

      final it = AppSettings.language == 'it';

      Future<bool> dato(Permission p) async { try { return await p.isGranted; } catch (_) { return false; } }
      final voci = <List<Object>>[
        [it ? 'Posizione' : 'Location', await dato(Permission.location)],
        [it ? 'Posizione "sempre"' : 'Location "always"', await dato(Permission.locationAlways)],
        [it ? 'Notifiche' : 'Notifications', await dato(Permission.notification)],
        [it ? 'Batteria senza restrizioni' : 'Unrestricted battery', await dato(Permission.ignoreBatteryOptimizations)],
        [it ? 'Blocco dati (VPN)' : 'Data block (VPN)', vpnOk],
      ];
      final tuttoOk = voci.every((v) => v[1] == true);
      if (mounted) {
        setState(() => _working = false);
        final goSettings = await showDialog<bool>(context: context, builder: (ctx) => AlertDialog(
          title: Text(tuttoOk ? (it ? 'Tutto pronto' : 'All set') : L.t('perm_partial_t')),
          content: Column(mainAxisSize: MainAxisSize.min, crossAxisAlignment: CrossAxisAlignment.start, children: [
            for (final v in voci) Padding(padding: const EdgeInsets.symmetric(vertical: 3), child: Row(children: [
              Icon(v[1] == true ? Icons.check_circle : Icons.cancel, size: 18,
                  color: v[1] == true ? kEmerald : Colors.red),
              const SizedBox(width: 8),
              Expanded(child: Text(v[0] as String, style: const TextStyle(fontSize: 13.5))),
            ])),
            if (!tuttoOk) Padding(padding: const EdgeInsets.only(top: 10),
              child: Text(L.t('perm_partial_b'), style: const TextStyle(fontSize: 14, height: 1.4))),
          ]),
          actions: [
            if (!tuttoOk) TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(L.t('perm_later'))),
            ElevatedButton(
              style: ElevatedButton.styleFrom(backgroundColor: kEmerald, foregroundColor: Colors.white),
              onPressed: () => Navigator.pop(ctx, !tuttoOk),
              child: Text(tuttoOk ? 'OK' : L.t('perm_open_set'))),
          ]));
        if (goSettings == true) { await openAppSettings(); }
      }
    }
    if (!mounted) return;
    Navigator.pushReplacement(context, MaterialPageRoute(builder: (_) => const MainScreen()));
  }

  void _skip() {
    Navigator.pushReplacement(context, MaterialPageRoute(builder: (_) => const MainScreen()));
  }

  Widget _permRow(IconData icon, String title, String desc) => Padding(
    padding: const EdgeInsets.only(bottom: 18),
    child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Container(width: 42, height: 42,
        decoration: BoxDecoration(color: Colors.white.withOpacity(0.12), borderRadius: BorderRadius.circular(10)),
        child: Icon(icon, color: kGold, size: 22)),
      const SizedBox(width: 14),
      Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text(title, style: const TextStyle(color: Colors.white, fontSize: 15, fontWeight: FontWeight.w600)),
        const SizedBox(height: 3),
        Text(desc, style: TextStyle(color: Colors.white.withOpacity(0.8), fontSize: 14, height: 1.4)),
      ])),
    ]),
  );

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: kEmerald,
      body: SafeArea(child: Column(children: [
        Expanded(child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(28, 32, 28, 16),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            const Text('Φ', style: TextStyle(color: kGold, fontSize: 44, fontWeight: FontWeight.w300, height: 1.0)),
            const SizedBox(height: 16),
            Text(L.t('perm_title'), style: const TextStyle(color: Colors.white, fontSize: 24, fontWeight: FontWeight.bold)),
            const SizedBox(height: 10),
            Text(L.t('perm_intro'), style: TextStyle(color: Colors.white.withOpacity(0.85), fontSize: 15, height: 1.5)),
            const SizedBox(height: 28),
            _permRow(Icons.location_on, L.t('perm_loc'), L.t('perm_loc_d')),

            Container(
              margin: const EdgeInsets.only(bottom: 18, left: 56),
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(color: Colors.white.withOpacity(0.10), borderRadius: BorderRadius.circular(10),
                border: Border.all(color: kGold.withOpacity(0.5))),
              child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
                const Icon(Icons.touch_app, color: kGold, size: 17),
                const SizedBox(width: 9),
                Expanded(child: Text(L.t('perm_loc_guide'),
                  style: TextStyle(color: Colors.white.withOpacity(0.9), fontSize: 13.5, height: 1.45))),
              ])),
            _permRow(Icons.vpn_lock, L.t('perm_vpn'), L.t('perm_vpn_d')),
            _permRow(Icons.battery_saver, L.t('perm_battery'), L.t('perm_battery_d')),
          ]),
        )),
        Padding(padding: const EdgeInsets.symmetric(horizontal: 28), child: SizedBox(width: double.infinity, child: ElevatedButton(
          style: ElevatedButton.styleFrom(backgroundColor: Colors.white, foregroundColor: kEmerald, padding: const EdgeInsets.symmetric(vertical: 16), shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(30))),
          onPressed: _working ? null : _grantAll,
          child: Text(_working ? '...' : L.t('perm_grant'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold))))),
        TextButton(onPressed: _working ? null : _skip, child: Text(L.t('perm_skip'), style: TextStyle(color: Colors.white.withOpacity(0.6)))),
        const SizedBox(height: 16),
      ])),
    );
  }
}

class MainScreen extends StatefulWidget {
  const MainScreen({super.key});
  @override State<MainScreen> createState() => _MainScreenState();
}
class _MainScreenState extends State<MainScreen> with WidgetsBindingObserver {
  bool _arrivoInCorso = false;
  bool _terminaAperta = false;

  bool _primaLetturaFatta = false;

  Future<void> _confermaTermina() async {
    if (_terminaAperta || !mounted) return;
    _terminaAperta = true;
    try {
      final si = await showDialog<bool>(context: context, builder: (ctx) => AlertDialog(
        title: Text(L.t('term_tit')),

        content: Text('${L.t('term_testo')}${appState.vpnActive ? ' ${L.t('term_blocco')}' : ''}\n\n${L.t('term_batt')}',
            style: const TextStyle(fontSize: 14, height: 1.45)),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(L.t('annulla'))),
          TextButton(onPressed: () => Navigator.pop(ctx, true),
            style: TextButton.styleFrom(foregroundColor: Colors.red.shade700), child: Text(L.t('term_si'))),
        ]));
      if (si == true) await DriveChannel.terminaConfermato();
    } finally {
      _terminaAperta = false;
    }
  }
  Timer? _poll;
  Timer? _uiTick;
  bool   _vpnReady     = false;
  bool   _booted       = false;
  bool   _locAlwaysOk  = true;
  bool   _permMancanti = false;
  Map?   _rtDiagnosi;
  Map?   _avvio;
  Map?   _salute;

  Map<String, int> _impVistiId = {};
  bool   _gestoControllato = false;
  bool   _noConnection = false;
  String _buildMismatch = '';
  StreamSubscription<List<ConnectivityResult>>? _connSub;
  List<Map> _sessions  = [];
  int    _weekCount    = 0;
  double _weekKm       = 0;
  int    _weekMin      = 0;

  final String _mottoKey = 'motto_${Random().nextInt(10) + 1}';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _boot();
  }

  Future<void> _checkLocAlways() async {
    if (kIsWeb) return;
    try {
      final st = await Permission.locationAlways.status;
      if (mounted && _locAlwaysOk != st.isGranted) setState(() => _locAlwaysOk = st.isGranted);
    } catch (_) {}
  }

  Future<void> _checkPermessi() async {
    if (kIsWeb) return;
    try {

      final sp = await SharedPreferences.getInstance();
      final grezzo = sp.getString('st_imp_visti_id') ?? '{}';
      final letti = <String, int>{};
      try {
        final m = jsonDecode(grezzo);
        if (m is Map) m.forEach((k, v) { if (v is int) letti[k.toString()] = v; });
      } catch (_) {}
      if (mounted && letti.toString() != _impVistiId.toString()) setState(() => _impVistiId = letti);
    } catch (_) {}
    try {
      final loc   = await Permission.location.isGranted;
      final notif = await Permission.notification.isGranted;
      final manca = !loc || !notif;
      if (mounted && _permMancanti != manca) setState(() => _permMancanti = manca);
    } catch (_) {}
  }

  Future<void> _loadRtDiagnosi() async {
    if (kIsWeb) return;
    try {
      final a = await DriveChannel.autoState();
      final d = a?['rtDiagnosi'];
      final av = a?['avvio'];
      final sa = a?['salute'];
      if (mounted) setState(() { _rtDiagnosi = (d is Map) ? d : null; _avvio = (av is Map) ? av : null; _salute = (sa is Map) ? sa : null; });
    } catch (_) {}
  }

  String _rtDurata(int ms) {
    final min = ms ~/ 60000;
    if (min < 1) return '< 1 min';
    if (min < 120) return '$min min';
    return '${min ~/ 60} h';
  }

  String _rtQuando(int ms) {
    final d = DateTime.fromMillisecondsSinceEpoch(ms);
    final ora = DateTime.now();
    String z(int v) => v.toString().padLeft(2, '0');
    final h = '${z(d.hour)}:${z(d.minute)}';
    final oggi = DateTime(ora.year, ora.month, ora.day);
    final giorno = DateTime(d.year, d.month, d.day);
    final diff = oggi.difference(giorno).inDays;
    if (diff == 0 && d.hour < 6) return L.t('rt_stanotte').replaceAll('{H}', h);
    if (diff == 0) return L.t('rt_oggi').replaceAll('{H}', h);
    if (diff == 1) return L.t('rt_ieri').replaceAll('{H}', h);
    return L.t('rt_giorno').replaceAll('{D}', '${z(d.day)}/${z(d.month)}').replaceAll('{H}', h);
  }

  String _rtTesto(Map d) {
    final tipo  = (d['tipo'] ?? '').toString();
    final causa = (d['causa'] ?? '').toString();
    final seg   = d['segnaleMs'];
    String c;
    switch (tipo) {
      case 'REBOOT':           c = L.t('rt_c_reboot'); break;
      case 'RIAVVIO_ANDROID':  c = L.t('rt_c_android'); break;
      case 'CRASH':            c = L.t('rt_c_crash'); break;
      case 'KILL_MEMORIA':     c = L.t('rt_c_mem'); break;
      case 'RICHIESTA_UTENTE': c = L.t('rt_c_user'); break;
      case 'TERMINA_UTENTE':   c = L.t('rt_c_termina'); break;
      case 'PROCESSO_TERMINATO':

        if (causa.startsWith('AGGIORNAMENTO_APP')) { c = L.t('rt_c_upd'); break; }
        c = (causa.startsWith('NON_DETERMINABILE') || causa.startsWith('UNKNOWN') || causa.startsWith('SIGNALED_SIGKILL'))
            ? L.t('rt_c_nd') : L.t('rt_c_sys');
        break;
      default:                 c = L.t('rt_c_nd');
    }

    var da = L.t('rt_da_ignoto');
    final ril = d['rilevataMs'];
    if (seg is int && seg > 0 && ril is int && ril >= seg) da = _rtDurata(ril - seg);
    final quando = (seg is int && seg > 0) ? _rtQuando(seg) : L.t('rt_da_ignoto');
    var testo = L.t('rt_int_b2').replaceAll('{Q}', quando).replaceAll('{T}', da).replaceAll('{C}', c);

    final acc = d['accensioneMs'];
    if (tipo == 'REBOOT' && seg is int && seg > 0 && acc is int && acc > seg) {
      final ds = d['daSola'];
      final q = quando.isEmpty ? quando : quando[0].toLowerCase() + quando.substring(1);

      final breve = acc - seg <= 15 * 60 * 1000;
      testo = L.t(breve ? 'rt_reboot' : 'rt_reboot_lungo').replaceAll('{Q}', q).replaceAll('{R}', _rtQuando(acc))
          .replaceAll('{S}', ds == true ? L.t('rt_reboot_sola') : ds == false ? L.t('rt_reboot_app') : L.t('rt_reboot_nd'));
    }

    if ((d['azione'] ?? '') == 'batteria') testo = '$testo\n${L.t('rt_batt')}';
    return testo;
  }

  Future<void> _saluteFix(String id) async {
    if (id == 'vpn') {
      final ok = await DriveChannel.prepareVpn();

      if (!ok && _salute?['qualcheVpn'] == true && mounted) {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(L.t('st_vpn_dopo')), duration: const Duration(seconds: 6)));
      }
    } else if (id == 'posizione_sempre') {

      await Navigator.push(context, MaterialPageRoute(builder: (_) => const LocationGuideScreen()));
    } else if (id == 'sentinella') {
      await DriveChannel.autoStart();
    } else if (id == 'ripartenza') {
      final nome = await DriveChannel.avvioCorreggi();
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(duration: const Duration(seconds: 8),
        content: Text(nome.isNotEmpty ? L.t('avv_aperta').replaceAll('{P}', nome) : L.t('avv_nonaperta'))));
    } else {
      await DriveChannel.saluteApri(id);
    }

    await Future.delayed(const Duration(milliseconds: 500));
    if (mounted) _loadRtDiagnosi();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {

    if (state == AppLifecycleState.resumed) {
      _startPolling();
      _startUiTick();
      _loadSessions();
      _checkLocAlways();
      _checkPermessi();
      _loadRtDiagnosi();
      _startConnectivity();
    } else if (state == AppLifecycleState.paused || state == AppLifecycleState.hidden) {
      _stopPolling();
      _stopUiTick();

      _primaLetturaFatta = false;
    }
  }

  Future<void> _boot() async {
    if (_booted) return;
    _booted = true;

    if (!AppSettings.autoStartEnabled) { await AppSettings.setAutoStartEnabled(true); }

    await DriveChannel.autoStart();
    if (mounted) setState(() {});

    _startPolling();
    _startUiTick();
    _loadSessions();
    _checkLocAlways();
    _checkPermessi();
    _loadRtDiagnosi();
    _startConnectivity();
    _checkBuild();
  }

  Future<void> _checkBuild() async {
    if (kIsWeb) return;
    final vp = await DriveChannel.versionePlay();
    if (mounted && vp != gVersionePlay) setState(() => gVersionePlay = vp);
    final b = await DriveChannel.buildCheck();
    if (b == null || !mounted) return;
    final bad = <String>[];
    b.forEach((k, v) { if (v != kBuild) bad.add('$k=$v'); });
    if (bad.isEmpty) return;
    setState(() => _buildMismatch = 'main.dart=$kBuild · ${bad.join(" · ")}');
  }

  Future<void> _startConnectivity() async {
    if (kIsWeb) return;
    try {
      final now = await Connectivity().checkConnectivity();
      _applyConnectivity(now);
      _connSub?.cancel();
      _connSub = Connectivity().onConnectivityChanged.listen(_applyConnectivity);
    } catch (_) {}
  }

  void _applyConnectivity(List<ConnectivityResult> result) {

    final none = result.isEmpty ||
        (result.length == 1 && result.first == ConnectivityResult.none);
    if (mounted && _noConnection != none) setState(() => _noConnection = none);
    else _noConnection = none;
  }

  void _startUiTick() {
    _uiTick?.cancel();
    _uiTick = Timer.periodic(const Duration(seconds: 1), (_) { if (mounted) setState(() {}); });
  }
  void _stopUiTick() { _uiTick?.cancel(); _uiTick = null; }

  void _startPolling() {
    _poll?.cancel();
    _poll = Timer.periodic(const Duration(milliseconds: 600), (_) => _refresh());
    _refresh();
  }

  void _stopPolling() {
    _poll?.cancel();
    _poll = null;

    if (_tachVoluto) { _tachVoluto = false; DriveChannel.tachimetro(false); }
    _tachTesto = null;
  }

  bool _tachVoluto = false;
  String? _tachTesto;
  Future<void> _aggiornaTachimetro(bool inTragitto) async {
    final inVista = _poll != null && mounted && (ModalRoute.of(context)?.isCurrent ?? true) && !inTragitto && !kIsWeb;
    if (inVista != _tachVoluto) { _tachVoluto = inVista; await DriveChannel.tachimetro(inVista); }
    if (!inVista) { _tachTesto = null; return; }
    final m = await DriveChannel.tachimetroLettura();
    _tachTesto = m?['testo'] as String?;

    if (m != null && m['attivo'] == false) _tachVoluto = false;
  }

  String _dataOra(int ms) {
    final d = DateTime.fromMillisecondsSinceEpoch(ms);
    String z(int v) => v.toString().padLeft(2, '0');
    return '${z(d.day)}/${z(d.month)} ${z(d.hour)}:${z(d.minute)}';
  }

  Future<void> _controllaGesto() async {
    if (_gestoControllato || kIsWeb || !mounted || !appState.statoLetto) return;
    _gestoControllato = true;
    final attiva = appState.isDriving || appState.isSlowing || appState.isReady || appState.vpnActive || appState.pausaFinoMs > 0;
    if (attiva) return;
    final ora = DateTime.now().millisecondsSinceEpoch;
    final rif = AppSettings.gestoRifMs;
    final uso = appState.gestoUltimoMs;
    if (rif <= 0) { await AppSettings.setGesto(ora, 30); return; }
    if (uso > rif) { await AppSettings.setGesto(uso, 30); return; }
    final giorni = AppSettings.gestoIntGg;
    if (ora - rif < giorni * 86400000) return;
    if (!mounted) return;
    final quando = uso > 0 ? L.t('gst_ultimo').replaceAll('{D}', _dataOra(uso)) : L.t('gst_mai');
    final chiaro = await showDialog<bool>(context: context, builder: (ctx) => AlertDialog(
      title: Row(children: [const Icon(Icons.vibration, color: kEmerald), const SizedBox(width: 8),
        Expanded(child: Text(L.t('gst_t'), style: const TextStyle(fontSize: 16)))]),
      content: Text('$quando\n\n${L.t('gst_come')}', style: const TextStyle(fontSize: 13, height: 1.45)),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(L.t('gst_rivedi'))),
        TextButton(onPressed: () => Navigator.pop(ctx, true),
          style: TextButton.styleFrom(foregroundColor: kEmerald), child: Text(L.t('gst_si'))),
      ]));

    if (chiaro == true) await AppSettings.setGesto(ora, giorni * 2);
    else if (chiaro == false) {
      await AppSettings.setGesto(ora, 30);
      if (mounted) Navigator.push(context, MaterialPageRoute(builder: (_) => const ManualScreen()));
    }
  }

  String _oraHHmm(int ms) {
    final d = DateTime.fromMillisecondsSinceEpoch(ms);
    return '${d.hour.toString().padLeft(2, '0')}:${d.minute.toString().padLeft(2, '0')}';
  }

  Future<void> _refresh() async {
    if (!mounted) return;
    final state = await DriveChannel.getState();
    if (state != null && mounted) {
      final wasActive = appState.isDriving || appState.isSlowing || appState.isReady;
      appState.updateDriveState(state);

      if (state['chiediTermina'] == true) _gestoControllato = true;
      if (!_gestoControllato) _controllaGesto();
      final isActive = appState.isDriving || appState.isSlowing || appState.isReady;

      if (wasActive && !isActive) _loadSessions();
    }
    if (!_primaLetturaFatta && mounted) setState(() => _primaLetturaFatta = true);
    await _aggiornaTachimetro(appState.svcRunning || appState.isDriving || appState.isSlowing || appState.isReady);

    if (state?['apriCondividi'] == true && mounted && !impostazioniBloccate()) {
      Navigator.push(context, MaterialPageRoute(builder: (_) => const CondividiScreen()));
    }

    if (state?['chiediTermina'] == true && mounted) _confermaTermina();
    if (kIsWeb && mounted) setState(() {});
  }

  Future<void> _loadSessions() async {
    if (!mounted) return;

    await AppSettings.reload();
    if (!mounted) return;
    final all = AppSettings.getSessions();
    final today = DateTime.now();
    final weekAgo = today.subtract(const Duration(days: 7));
    final filtered = <Map>[];
    int wCount = 0; double wKm = 0; int wMin = 0;
    for (final s in all) {
      try {
        final ms = (s['start'] as num).toInt();
        final d = DateTime.fromMillisecondsSinceEpoch(ms);
        if (d.year == today.year && d.month == today.month && d.day == today.day) {
          filtered.add(s);
        }
        if (d.isAfter(weekAgo)) {
          wCount++;
          wKm  += ((s['km']  as num?)?.toDouble() ?? 0);
          wMin += ((s['dur'] as num?)?.toInt() ?? 0);
        }
      } catch (_) {}
    }
    setState(() {
      _sessions = filtered.reversed.toList();
      _weekCount = wCount; _weekKm = wKm; _weekMin = wMin;
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _stopPolling();
    _stopUiTick();
    _connSub?.cancel();
    super.dispose();
  }

  String _sessionTimer() {
    if (appState.startMs == 0) return '';
    final dur = DateTime.now().difference(DateTime.fromMillisecondsSinceEpoch(appState.startMs));
    final h = dur.inHours; final m = dur.inMinutes % 60; final s = dur.inSeconds % 60;
    if (h > 0) return '${h}h ${m.toString().padLeft(2,"0")}m';
    return '${m.toString().padLeft(2,"0")}:${s.toString().padLeft(2,"0")}';
  }

  String _closingCountdown() {
    if (appState.closingInMs < 0) return '';
    final rem = appState.closingInMs ~/ 1000;
    if (rem <= 0) return '';
    final m = rem ~/ 60; final s = rem % 60;
    return '${m.toString().padLeft(2,"0")}:${s.toString().padLeft(2,"0")}';
  }

  Future<void> _segnaVisto(String id) async {
    final ora = DateTime.now().millisecondsSinceEpoch;
    final nuovi = Map<String, int>.from(_impVistiId)..[id] = ora;
    try {
      final p = await SharedPreferences.getInstance();
      await p.setString('st_imp_visti_id', jsonEncode(nuovi));
    } catch (_) {}
    if (mounted) setState(() => _impVistiId = nuovi);
  }

  bool _vistoDaPoco(String id) {
    final ms = _impVistiId[id];
    return ms != null && ms > 0 && DateTime.now().millisecondsSinceEpoch - ms < 7 * 24 * 3600 * 1000;
  }

  List<_Avviso> _avvisi() {
    final out = <_Avviso>[];

    if (_buildMismatch.isNotEmpty) {
      out.add(_Avviso(colore: Colors.purple.shade700, icona: Icons.warning_amber_rounded,
          titolo: 'File di versioni diverse!', testo: _buildMismatch));
    }
    if (kIsWeb) return out;
    final s = _salute, a = _avvio;
    final voci = (s != null && s['voci'] is List) ? (s['voci'] as List).whereType<Map>().toList() : <Map>[];
    final altraVpn = s?['altraVpn'] == true;
    final avvioStato = (a?['stato'] ?? '').toString();
    final mancano = voci.where((v) => v['esito'] == 'MANCA' && v['livello'] != 'FACOLTATIVO')

        .where((v) => !(v['id'] == 'ripartenza' && avvioStato.isNotEmpty)).toList();

    _Avviso daVoce(Map v, bool grave) {
      var id = (v['id'] ?? '').toString();
      final colore = grave ? Colors.red.shade700 : Colors.orange.shade800;
      final icona = grave ? Icons.gpp_bad_outlined : Icons.health_and_safety_outlined;
      final idOriginale = id;
      if (id == 'risparmio' && v['livello'] == 'INDISPENSABILE') {
        return _Avviso(colore: colore, icona: icona, titolo: L.t('st_risparmio_gps_t'), testo: L.t('st_risparmio_gps_f'),
            tasto: L.t('st_risparmio_b'), azione: () => _saluteFix('risparmio'));
      }

      if (id == 'vpn' && altraVpn) id = 'altra_vpn';
      return _Avviso(colore: colore, icona: icona, titolo: L.t('st_${id}_t'), testo: L.t('st_${id}_f'),
          extra: id == 'vpn' ? L.t('st_vpn_sicura') : null,
          tasto: L.t('st_${id}_b'), azione: () => _saluteFix(id),
          capito: grave ? null : () => _segnaVisto(idOriginale));
    }

    for (final v in mancano.where((v) => v['livello'] == 'INDISPENSABILE')) {
      out.add(daVoce(v, true));
    }

    Future<void> correggi() async {
      final nome = await DriveChannel.avvioCorreggi();
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(duration: const Duration(seconds: 8),
        content: Text(nome.isNotEmpty ? L.t('avv_aperta').replaceAll('{P}', nome) : L.t('avv_nonaperta'))));
      _loadRtDiagnosi();
    }
    if (avvioStato == 'BLOCCATO' || avvioStato == 'ANCORA_BLOCCATO') {
      if (a?['inVerifica'] == true) {

        out.add(_Avviso(colore: Colors.orange.shade800, icona: Icons.restart_alt, titolo: L.t('avv_blocc_t'),
            testo: L.t('st_inverifica'), tasto: L.t('st_riapri'), azione: correggi));
      } else {
        final acc = a?['accensioneMs'];
        final quando = (acc is int && acc > 0) ? _dataOra(acc) : '—';
        final pagina = (a?['pagina'] ?? '').toString();
        final corpo = '${L.t(avvioStato == 'ANCORA_BLOCCATO' ? 'avv_ancora_b' : 'avv_blocc_b').replaceAll('{D}', quando)}'
            '${pagina.isNotEmpty ? '\n${L.t('avv_pagina').replaceAll('{P}', pagina)}' : ''}';
        out.add(_Avviso(colore: Colors.orange.shade800, icona: Icons.restart_alt, titolo: L.t('avv_blocc_t'),
            testo: corpo, tasto: L.t('st_ripartenza_b'), azione: correggi));
      }
    }

    for (final v in mancano.where((v) => v['livello'] == 'IMPORTANTE')) {
      if (_vistoDaPoco((v['id'] ?? '').toString())) continue;
      out.add(daVoce(v, false));
    }

    final rt = _rtDiagnosi;
    if (rt != null) {
      out.add(_Avviso(colore: Colors.orange.shade800, icona: Icons.info_outline, titolo: L.t('h_rt_tit'),
          testo: _rtTesto(rt),
          tasto: (rt['azione'] ?? '') == 'batteria' ? L.t('st_batteria_b') : null,
          azione: (rt['azione'] ?? '') == 'batteria'
              ? () async { await DriveChannel.saluteApri('batteria'); if (mounted) _loadRtDiagnosi(); } : null,
          capito: () async { await DriveChannel.runtimeDiagnosiVista(); if (mounted) setState(() => _rtDiagnosi = null); }));
    }

    if (avvioStato == 'MANUALE') {
      out.add(_Avviso(colore: Colors.orange.shade800, icona: Icons.restart_alt, titolo: L.t('avv_manuale_t'),
          testo: L.t('avv_manuale_b').replaceAll('{N}', (a?['conta'] ?? '').toString()),
          capito: () async { await DriveChannel.avvioManualeVisto(); if (mounted) setState(() => _avvio = null); }));
    } else if (avvioStato == 'RISOLTO') {
      out.add(_Avviso(colore: kEmerald, icona: Icons.check_circle_outline, titolo: L.t('avv_risolto_t'),
          testo: L.t('avv_risolto_b'),
          capito: () async { await DriveChannel.avvioRisoltoVisto(); if (mounted) setState(() => _avvio = null); }));
    }

    if (s?['nonServeOra'] == true) {
      out.add(_Avviso(colore: Colors.blueGrey.shade600, icona: Icons.wifi_off, titolo: L.t('st_tit_info'),
          testo: L.t('st_nonserve')));
    }
    return out;
  }

  Widget _cartaAvviso(_Avviso a) => Container(
    width: double.infinity,
    padding: const EdgeInsets.fromLTRB(14, 12, 8, 4),
    decoration: BoxDecoration(
      color: a.colore.withOpacity(0.10),
      borderRadius: BorderRadius.circular(14),
      border: Border.all(color: a.colore.withOpacity(0.6), width: 1.2),
    ),
    child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Icon(a.icona, color: a.colore, size: 22),
        const SizedBox(width: 10),
        Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(a.titolo, style: TextStyle(color: a.colore, fontSize: 15, fontWeight: FontWeight.w700)),
          const SizedBox(height: 4),
          Text(a.testo, style: const TextStyle(fontSize: 13.5, height: 1.4)),
          if (a.extra != null) Padding(padding: const EdgeInsets.only(top: 4),
            child: Text(a.extra!, style: const TextStyle(fontSize: 12.5, height: 1.35, color: Colors.grey))),
        ])),
      ]),
      Align(alignment: Alignment.centerRight, child: Wrap(spacing: 4, children: [
        if (a.capito != null) TextButton(onPressed: a.capito,
            child: Text(L.t('rt_ok'), style: const TextStyle(color: Colors.grey))),
        if (a.tasto != null && a.azione != null) TextButton(onPressed: a.azione,
            child: Text(a.tasto!, style: TextStyle(color: a.colore, fontWeight: FontWeight.bold))),
      ])),
    ]),
  );

  Widget _riquadroStato(String gps) {
    final pausa = !appState.svcRunning && appState.pausaFinoMs > 0;
    final tragitto = appState.isDriving || appState.isSlowing || appState.isReady;
    final closing = _closingCountdown();
    final timer = _sessionTimer();
    Color colore; IconData icona; String titolo; String sotto; String info;
    if (pausa) {
      colore = kGold; icona = Icons.pause_circle_outline;
      titolo = '${L.t('pausa_fino')} ${_oraHHmm(appState.pausaFinoMs)}';
      sotto = L.t('h_pausa_s'); info = L.t('pausa_sub');
    } else if (tragitto) {
      colore = appState.isReady ? Colors.amber.shade700 : kAzzurro;
      icona = appState.isReady ? Icons.flag_outlined : Icons.shield;
      titolo = appState.isDriving ? L.t('h_attiva_t') : (appState.isSlowing ? L.t('state_slow') : L.t('state_ready'));
      final parti = <String>[
        appState.vpnActive ? L.t('vpn_on') : L.t('vpn_off'),
        if (timer.isNotEmpty) timer,
        if (appState.sessionKm > 0) '${appState.sessionKm.toStringAsFixed(1)} km',
        if (appState.vpnActive) L.t('nav_free'),
      ];
      sotto = parti.join(' · ');
      if (closing.isNotEmpty) sotto = '${L.t('closing_in')} $closing\n$sotto';
      info = L.t('h_info_guida');
    } else if (appState.svcRunning) {

      colore = Colors.grey; icona = Icons.shield_outlined;
      titolo = L.t('h_pronta_t');
      sotto = L.t('h_pronta_s').replaceAll('{S}', '${AppSettings.threshold}');
      info = L.t('h_info_auto');
    } else if (appState.ascolto) {
      colore = Colors.grey; icona = Icons.sensors;
      titolo = L.t('h_auto_t'); sotto = L.t('h_auto_s'); info = L.t('h_info_auto');
    } else {
      colore = Colors.orange.shade800; icona = Icons.sensors_off;
      titolo = L.t('h_ferma_t'); sotto = L.t('h_ferma_s'); info = L.t('h_info_auto');
    }
    info = '$info\n\nGPS: $gps';
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.fromLTRB(14, 12, 4, 12),
      decoration: BoxDecoration(
        color: colore.withOpacity(0.14),
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: colore.withOpacity(0.6), width: 1.2),
      ),
      child: Row(children: [
        Icon(icona, color: colore, size: 26),
        const SizedBox(width: 12),
        Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(titolo, style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
          const SizedBox(height: 3),
          Text(sotto, style: const TextStyle(fontSize: 13.5, height: 1.35, color: Colors.grey)),
        ])),
        tastoInfo(context, L.t('st_tit_info'), info),
      ]),
    );
  }

  Widget? _tastoPrincipale() {
    if (kIsWeb) return null;
    Widget tasto(IconData i, String t, VoidCallback? f) => SizedBox(width: double.infinity, child: ElevatedButton.icon(
      style: ElevatedButton.styleFrom(
        backgroundColor: kVerdeTasto, foregroundColor: glifoSu(kVerdeTasto),
        elevation: 6, shadowColor: Colors.black,
        padding: const EdgeInsets.symmetric(vertical: 16, horizontal: 12),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16))),
      onPressed: f,
      icon: Icon(i, size: 22),
      label: Text(t, textAlign: TextAlign.center, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.bold)),
    ));
    if (appState.isReady) {

      return tasto(Icons.check_circle_outline, L.t('btn_end'), _arrivoInCorso ? null : () async {
        setState(() => _arrivoInCorso = true);
        try {
          await DriveChannel.arrived();
          await Future.delayed(const Duration(milliseconds: 800));
          _loadSessions();
        } finally {
          if (mounted) setState(() => _arrivoInCorso = false);
        }
      });
    }
    if (appState.vpnActive) return null;
    if (!appState.svcRunning && appState.pausaFinoMs > 0) {
      return tasto(Icons.play_arrow, L.t('riprendi'), () async { await DriveChannel.riprendi(); await _refresh(); });
    }
    if (!appState.svcRunning) {
      return tasto(Icons.shield_outlined, L.t('reactivate'), () async {
        final partita = await DriveChannel.start();
        await _refresh();
        if (!partita && mounted) {
          _loadRtDiagnosi();
          ScaffoldMessenger.of(context).showSnackBar(SnackBar(duration: const Duration(seconds: 6),
            content: Text(L.t('avvio_rifiutato'))));
        }
      });
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final bool tragittoAttivo = appState.isDriving || appState.isSlowing || appState.isReady;

    final bool searching = appState.svcRunning && !appState.hadFix;
    final String gps = !appState.gpsEnabled
        ? L.t('gps_disabled')
        : !appState.svcRunning
        ? L.t('gps_inactive')
        : searching ? L.t('gps_searching')
        : appState.gpsLost ? L.t('gps_lost') : L.t('gps_active');

    final bool showDash = kIsWeb || searching || appState.gpsLost || !appState.gpsEnabled || !tragittoAttivo;
    final String vel = (!tragittoAttivo && _tachTesto != null) ? _tachTesto! :
        showDash ? '—' : (appState.speedIncerta ? 'N/A' : (appState.avgSpeed < 5 ? '0' : appState.avgSpeed.round().toString()));
    final bool velNumero = vel != '—' && vel != 'N/A';
    final bool pronto = kIsWeb || _primaLetturaFatta;
    final avvisi = _avvisi();
    final tasto = _tastoPrincipale();
    final dark = Theme.of(context).brightness == Brightness.dark;

    return Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent, elevation: 0,
        flexibleSpace: Container(decoration: const BoxDecoration(
          gradient: LinearGradient(colors: [Color(0xFF074D31), Color(0xFF13A868)], begin: Alignment.topLeft, end: Alignment.bottomRight))),
        title: Row(children: [
          const LighthouseIcon(size: 26),
          const SizedBox(width: 8),
          Column(crossAxisAlignment: CrossAxisAlignment.start, mainAxisSize: MainAxisSize.min, children: [
            const Text('Φάρος', style: TextStyle(color: Colors.white, fontSize: 19, fontWeight: FontWeight.w300, letterSpacing: 1, height: 1.0)),
            Text('PHAROS', style: TextStyle(color: Colors.white.withOpacity(0.6), fontSize: 9, letterSpacing: 3, height: 1.2)),
          ]),
        ]),
        actions: [
          IconButton(
            icon: const Icon(Icons.share_outlined, color: Colors.white),
            tooltip: L.t('share_t'),

            onPressed: impostazioniBloccate() ? null : () =>
                Navigator.push(context, MaterialPageRoute(builder: (_) => const CondividiScreen())),
          ),
          const SizedBox(width: 4),
          IconButton(
            icon: const Icon(Icons.settings_outlined, color: Colors.white),
            onPressed: () async {
              await Navigator.push(context, MaterialPageRoute(builder: (_) => const SettingsScreen()));
              _loadSessions();
            },
          ),
        ],
      ),
      body: RefreshIndicator(

        onRefresh: () async { _loadSessions(); _checkPermessi(); _loadRtDiagnosi(); await _refresh(); },
        child: SingleChildScrollView(
          physics: const AlwaysScrollableScrollPhysics(),

          padding: EdgeInsets.fromLTRB(20, 20, 20, 16 + MediaQuery.of(context).viewPadding.bottom),
          child: Column(children: [

            if (appState.userName.isNotEmpty)
              Text('${L.t("hello")} ${appState.userName}', textAlign: TextAlign.center,
                style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w600)),
            const SizedBox(height: 4),
            Text(L.t(_mottoKey), textAlign: TextAlign.center,
              style: TextStyle(fontSize: 14, fontStyle: FontStyle.italic,
                color: dark ? Colors.grey.shade400 : Colors.grey.shade600)),
            const SizedBox(height: 18),

            if (avvisi.isNotEmpty) ...[_cartaAvviso(avvisi.first), const SizedBox(height: 18)],

            ConstrainedBox(constraints: const BoxConstraints(minHeight: 100), child: Center(child: !pronto
              ? const SizedBox.shrink()
              : velNumero
              ? Column(mainAxisSize: MainAxisSize.min, children: [
                  Text(vel, style: TextStyle(fontSize: 72, fontWeight: FontWeight.bold, height: 1.0, color: Colors.orange.shade700)),
                  Text('km/h', style: TextStyle(fontSize: 14, color: Colors.grey.shade500)),
                ])
              : Column(mainAxisSize: MainAxisSize.min, children: [
                  Text(vel, style: TextStyle(fontSize: 30, fontWeight: FontWeight.w600, color: Colors.grey.shade500)),
                  const SizedBox(height: 2),
                  Text(L.t('h_vel_nd'), style: TextStyle(fontSize: 13, color: Colors.grey.shade500)),
                ]))),
            const SizedBox(height: 18),

            if (!kIsWeb) (pronto ? _riquadroStato(gps) : const SizedBox(height: 72)),

            if (tasto != null && pronto) ...[const SizedBox(height: 18), tasto],
            const SizedBox(height: 28),

            if (!tragittoAttivo) ...[
              OutlinedButton.icon(
                style: OutlinedButton.styleFrom(
                  foregroundColor: dark ? Colors.white : kEmerald,
                  side: BorderSide(color: kEmerald.withOpacity(0.7)),
                  padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 20),
                  shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14))),
                onPressed: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const TragittiScreen())),
                icon: const Icon(Icons.directions_car_outlined, size: 20),
                label: Text(L.t('h_tragitti'), style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
              ),
              const SizedBox(height: 24),
            ],
            Padding(padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Text(L.t('home_farewell'), textAlign: TextAlign.center,
                style: TextStyle(fontSize: 13, fontStyle: FontStyle.italic, height: 1.5,
                  color: dark ? kGold.withOpacity(0.75) : kGold.withOpacity(0.9)))),
            const SizedBox(height: 16),
            Row(mainAxisAlignment: MainAxisAlignment.center, children: [
              const Text('Φ', style: TextStyle(color: kGold, fontSize: 13, fontWeight: FontWeight.w300)),
              const SizedBox(width: 6),
              Flexible(child: Text(etichettaVersione(), textAlign: TextAlign.center,
                  style: TextStyle(fontSize: 11, color: Colors.grey.shade500))),
            ]),
            const SizedBox(height: 8),
          ]),
        ),
      ),

      bottomNavigationBar: (appState.vpnActive && !kIsWeb)
        ? SafeArea(child: _EmergencySlider(onConfirm: () async {
            await DriveChannel.stopBarra();
            if (!mounted) return;
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(content: Text(L.t('emergency_done')), duration: const Duration(seconds: 4)));
            await Future.delayed(const Duration(milliseconds: 400));

            await _refresh();
            if (mounted) setState(() {});
          }))
        : null,
    );
  }
}

class _WeekStat extends StatelessWidget {
  final String value, label;
  const _WeekStat(this.value, this.label);
  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    return Column(children: [
      Text(value, style: const TextStyle(fontSize: 20, fontWeight: FontWeight.bold, color: kEmerald)),
      const SizedBox(height: 2),
      SizedBox(width: 104, child: Text(label, textAlign: TextAlign.center,
        style: TextStyle(fontSize: 12, color: dark ? Colors.grey.shade400 : Colors.grey.shade600))),
    ]);
  }
}

class TragittiScreen extends StatefulWidget {
  const TragittiScreen({super.key});
  @override State<TragittiScreen> createState() => _TragittiState();
}

class _TragittiState extends State<TragittiScreen> {
  String _periodo = 'exp_mese';
  int _da = 0;
  int _a = 0;

  static const _giorniIt = ['lunedì', 'martedì', 'mercoledì', 'giovedì', 'venerdì', 'sabato', 'domenica'];
  static const _giorniEn = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
  static const _mesiIt = ['gennaio','febbraio','marzo','aprile','maggio','giugno','luglio','agosto','settembre','ottobre','novembre','dicembre'];
  static const _mesiEn = ['January','February','March','April','May','June','July','August','September','October','November','December'];

  @override
  void initState() {
    super.initState();
    final ora = DateTime.now();
    _da = _indietro(ora, 1);
    _a = ora.millisecondsSinceEpoch;

    AppSettings.reload().then((_) { if (mounted) setState(() {}); });
  }

  int _indietro(DateTime ora, int mesi) {
    final ultimo = DateTime(ora.year, ora.month - mesi + 1, 0).day;
    return DateTime(ora.year, ora.month - mesi, ora.day > ultimo ? ultimo : ora.day).millisecondsSinceEpoch;
  }

  void _imposta(String k) {
    final ora = DateTime.now();
    var da = 0;
    switch (k) {
      case 'exp_mese':  da = _indietro(ora, 1); break;
      case 'exp_3mesi': da = _indietro(ora, 3); break;
      case 'exp_anno':  da = _indietro(ora, 12); break;
      default:          da = 0;
    }
    setState(() { _periodo = k; _da = da; _a = ora.millisecondsSinceEpoch; });
  }

  Future<DateTime?> _sceltaMese(String titolo, List<DateTime> mesi) {
    final it = AppSettings.language == 'it';
    return showDialog<DateTime>(context: context, builder: (ctx) => SimpleDialog(
      title: Text(titolo),
      children: [
        for (final m in mesi) SimpleDialogOption(onPressed: () => Navigator.pop(ctx, m),
          child: Text('${(it ? _mesiIt : _mesiEn)[m.month - 1]} ${m.year}', style: const TextStyle(fontSize: 15))),
      ]));
  }

  Future<void> _scegli(String k) async {
    if (k != 'exp_scegli') { _imposta(k); return; }
    final ora = DateTime.now();
    final mesi = <DateTime>[for (var i = 0; i < 24; i++) DateTime(ora.year, ora.month - i, 1)];
    final daMese = await _sceltaMese(L.t('exp_da'), mesi);
    if (daMese == null || !mounted) return;
    final aMese = await _sceltaMese(L.t('exp_a'), mesi.where((m) => !m.isBefore(daMese)).toList());
    if (aMese == null || !mounted) return;
    setState(() {
      _periodo = 'exp_scegli';
      _da = daMese.millisecondsSinceEpoch;
      _a = DateTime(aMese.year, aMese.month + 1, 1).millisecondsSinceEpoch - 1;
    });
  }

  String _z(int n) => n.toString().padLeft(2, '0');

  @override
  Widget build(BuildContext context) {
    final it = AppSettings.language == 'it';

    final tutti = AppSettings.getSessions().where((s) {
      final st = (s['start'] as num?)?.toInt() ?? 0;
      return st > 0 && st >= _da && st <= _a;
    }).toList()
      ..sort((x, y) => ((y['start'] as num?)?.toInt() ?? 0).compareTo((x['start'] as num?)?.toInt() ?? 0));
    var km = 0.0; var minuti = 0;
    for (final s in tutti) { km += (s['km'] as num?)?.toDouble() ?? 0.0; minuti += (s['dur'] as num?)?.toInt() ?? 0; }

    final mensili = AppSettings.getMensili().entries.where((e) {
      final p = e.key.split('-');
      if (p.length != 2) return false;
      final y = int.tryParse(p[0]), m = int.tryParse(p[1]);
      if (y == null || m == null) return false;
      final inizio = DateTime(y, m, 1).millisecondsSinceEpoch;
      final fine = DateTime(y, m + 1, 1).millisecondsSinceEpoch - 1;
      return inizio <= _a && fine >= _da && e.value is Map;
    }).toList()
      ..sort((x, y) => y.key.compareTo(x.key));

    final righe = <Widget>[];
    String? giornoAperto;
    for (final s in tutti) {
      final d = DateTime.fromMillisecondsSinceEpoch((s['start'] as num?)?.toInt() ?? 0);
      final g = '${(it ? _giorniIt : _giorniEn)[d.weekday - 1]} ${d.day} ${(it ? _mesiIt : _mesiEn)[d.month - 1]} ${d.year}';
      if (g != giornoAperto) {
        giornoAperto = g;
        righe.add(Padding(padding: const EdgeInsets.fromLTRB(16, 18, 16, 6),
          child: Text(g, style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: Colors.grey))));
      }
      final dur = (s['dur'] as num?)?.toInt() ?? 0;
      final k = (s['km'] as num?)?.toDouble() ?? 0.0;
      final mx = (s['maxKmh'] as num?)?.toDouble() ?? 0.0;
      final parti = <String>[
        '$dur ${L.t('sess_min')}',
        if (k > 0) '${k.toStringAsFixed(1)} km',
        if (mx > 0) '${L.t('sess_max')} ${mx.round()} km/h',
      ];
      righe.add(Padding(padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6), child: Row(
        crossAxisAlignment: CrossAxisAlignment.start, children: [
        SizedBox(width: 56, child: Text('${_z(d.hour)}:${_z(d.minute)}',
            style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600))),
        Expanded(child: Text(parti.join(' · '), style: const TextStyle(fontSize: 15))),
      ])));
    }

    return Scaffold(
      appBar: AppBar(title: Text(L.t('h_tragitti')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: ListView(padding: const EdgeInsets.only(bottom: 32), children: [

        Padding(padding: const EdgeInsets.fromLTRB(12, 14, 12, 4), child: Wrap(spacing: 8, runSpacing: 8, children: [
          for (final k in ['exp_mese', 'exp_3mesi', 'exp_anno', 'exp_tutto', 'exp_scegli'])
            ChoiceChip(label: Text(L.t(k)), selected: _periodo == k, onSelected: (_) => _scegli(k)),
        ])),

        Padding(padding: const EdgeInsets.symmetric(vertical: 14), child: Row(
          mainAxisAlignment: MainAxisAlignment.spaceEvenly, children: [
          _WeekStat('${tutti.length}', L.t('tr_viaggi')),
          _WeekStat(km.toStringAsFixed(0), L.t('tr_km')),
          _WeekStat((minuti / 60).toStringAsFixed(1), L.t('tr_ore')),
        ])),
        Divider(height: 1, color: Colors.grey.withOpacity(0.3)),
        if (tutti.isEmpty)
          Padding(padding: const EdgeInsets.all(24),
            child: Text(L.t('tr_vuoto'), textAlign: TextAlign.center, style: const TextStyle(fontSize: 15, color: Colors.grey)))
        else ...righe,
        if (mensili.isNotEmpty) ...[
          const SizedBox(height: 12),
          Divider(height: 1, color: Colors.grey.withOpacity(0.3)),
          Riga(titolo: L.t('tr_riassunti'), info: L.t('tr_riassunti_i')),
          for (final e in mensili) Builder(builder: (_) {
            final p = e.key.split('-');
            final m = e.value as Map;
            final nome = '${(it ? _mesiIt : _mesiEn)[int.parse(p[1]) - 1]} ${p[0]}';
            final riga = L.t('tr_mese_riga')
                .replaceAll('{N}', '${(m['n'] as num?)?.toInt() ?? 0}')
                .replaceAll('{K}', ((m['km'] as num?)?.toDouble() ?? 0.0).toStringAsFixed(0))
                .replaceAll('{M}', '${((m['maxKmh'] as num?)?.toDouble() ?? 0.0).round()}');
            return Padding(padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6), child: Column(
              crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(nome, style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
              Text(riga, style: const TextStyle(fontSize: 14, color: Colors.grey)),
            ]));
          }),
        ],
      ])),
    );
  }
}

class _EmergencySlider extends StatefulWidget {
  final Future<void> Function() onConfirm;
  const _EmergencySlider({required this.onConfirm});
  @override State<_EmergencySlider> createState() => _EmergencySliderState();
}
class _EmergencySliderState extends State<_EmergencySlider> {
  double _drag = 0;
  bool   _dragging = false;
  bool   _confirmed = false;
  static const double _knob = 46;
  static const double _barH = 54;

  void _onStart(DragStartDetails d) { if (!_confirmed) setState(() => _dragging = true); }

  void _onUpdate(DragUpdateDetails d, double maxTravel) {
    if (_confirmed || maxTravel <= 0) return;
    setState(() { _drag = (_drag + d.delta.dx / maxTravel).clamp(0.0, 1.0); });
  }

  void _onEnd(DragEndDetails d) async {
    if (_confirmed) return;
    if (_drag > 0.85) {
      setState(() { _drag = 1; _confirmed = true; });
      await widget.onConfirm();
      if (mounted) setState(() { _drag = 0; _dragging = false; _confirmed = false; });
    } else {
      setState(() { _drag = 0; _dragging = false; });
    }
  }

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 10),
      child: LayoutBuilder(builder: (context, constraints) {
        final trackW = constraints.maxWidth;
        final maxTravel = trackW - _knob - 8;
        return Container(
          height: _barH,
          decoration: BoxDecoration(
            color: Color.lerp(Colors.red.withOpacity(0.07), Colors.red.withOpacity(0.30), _drag),
            borderRadius: BorderRadius.circular(_barH / 2),
            border: Border.all(color: Colors.red.withOpacity(_dragging ? 0.45 : 0.30)),
          ),
          child: Stack(alignment: Alignment.centerLeft, children: [

            Center(child: Opacity(
              opacity: (1 - _drag * 1.6).clamp(0.0, 1.0),
              child: Row(mainAxisSize: MainAxisSize.min, children: [
                Text(L.t('emergency'),
                  style: TextStyle(color: Colors.red.shade700, fontSize: 12, fontWeight: FontWeight.bold, letterSpacing: 0.5)),
                const SizedBox(width: 6),
                Icon(Icons.keyboard_double_arrow_right, color: Colors.red.shade400, size: 18),
              ]),
            )),

            Positioned(
              left: 4 + _drag * maxTravel,
              child: GestureDetector(
                onHorizontalDragStart: _onStart,
                onHorizontalDragUpdate: (d) => _onUpdate(d, maxTravel),
                onHorizontalDragEnd: _onEnd,
                child: Container(
                  width: _knob, height: _knob,
                  decoration: BoxDecoration(
                    color: Colors.red, shape: BoxShape.circle,
                    boxShadow: [BoxShadow(color: Colors.red.withOpacity(0.4), blurRadius: 8, offset: const Offset(0, 2))],
                  ),
                  child: Icon(_confirmed ? Icons.check : Icons.power_settings_new, color: Colors.white, size: 24),
                ),
              ),
            ),
          ]),
        );
      }),
    );
  }
}

class SettingsScreen extends StatefulWidget {
  const SettingsScreen({super.key});
  @override State<SettingsScreen> createState() => _SetState();
}
class _SetState extends State<SettingsScreen> {
  late TextEditingController _name;
  Map? _auto;
  int  _logRighe = -1;
  Map? _faseA;

  Future<void> _caricaFaseA() async {
    final f = await DriveChannel.faseAStato();
    if (mounted) setState(() => _faseA = f);
  }

  @override void initState()  {
    super.initState();
    _name = TextEditingController(text: AppSettings.userName);
    _refreshAutoState();
    _refreshLogSize();
    _caricaFaseA();

    _bloccoVisto = _locked;
    appState.addListener(_suStato);
  }
  bool _bloccoVisto = false;
  void _suStato() {
    final b = _locked;
    if (b != _bloccoVisto && mounted) setState(() => _bloccoVisto = b);
  }
  @override void dispose()    { appState.removeListener(_suStato); _name.dispose(); super.dispose(); }

  Future<void> _refreshLogSize() async {
    if (kIsWeb) return;
    final n = await DriveChannel.logSize();
    if (mounted) setState(() => _logRighe = n);
  }

  Future<void> _refreshAutoState() async {
    if (kIsWeb) return;
    var a = await DriveChannel.autoState();

    final enabled = a?['enabled'] as bool? ?? false;
    final running = a?['running'] as bool? ?? false;
    final driving = a?['driving'] as bool? ?? false;
    if (enabled && !running && !driving) {
      await DriveChannel.autoStart();
      await Future.delayed(const Duration(milliseconds: 400));
      a = await DriveChannel.autoState();
    }
    if (!mounted) return;
    setState(() { _auto = a; });
  }

  Future<void> _runAutoTest() async {
    final t = await DriveChannel.autoTest();
    if (!mounted || t == null) return;
    final enabled = t['enabled'] as bool? ?? false;
    final accel   = t['accel']   as bool? ?? false;
    final battOk  = t['battOk']  as bool? ?? false;
    final locOk   = t['locOk']   as bool? ?? false;
    final alive   = t['alive']   as bool? ?? false;

    final driving = t['driving'] as bool? ?? false;

    final gpsOn = t['gpsOn'] as bool? ?? true;

    final hibernOk = t['hibernOk'] as bool? ?? true;

    final problems = <String>[];
    if (!gpsOn)    problems.add(L.t('auto_t_gps'));
    if (!hibernOk) problems.add(L.t('auto_t_hibern'));
    if (!enabled) problems.add(L.t('auto_t_off'));
    if (!accel)   problems.add(L.t('auto_t_accel'));
    if (!locOk)   problems.add(L.t('auto_t_loc'));
    if (!battOk)  problems.add(L.t('auto_t_batt'));
    if (enabled && !alive && !driving) problems.add(L.t('auto_t_dead'));

    final ok = problems.isEmpty;
    await showDialog(context: context, builder: (_) => AlertDialog(
      icon: Icon(ok ? Icons.check_circle : Icons.warning_amber_rounded,
                 color: ok ? kEmerald : Colors.orange, size: 40),
      title: Text(L.t(ok ? 'auto_t_ok' : 'auto_t_ko'), style: const TextStyle(fontSize: 17)),
      content: Text(
        ok ? L.t('auto_t_ok_sub') : problems.join('\n\n'),
        style: const TextStyle(fontSize: 13, height: 1.4)),
      actions: [

        if (!hibernOk) TextButton(
          onPressed: () async {
            Navigator.pop(context);
            await openAppSettings();
            await _refreshAutoState();
          },
          child: Text(L.t('perm_open_set'))),
        if (!battOk) TextButton(
          onPressed: () async {
            Navigator.pop(context);
            await Permission.ignoreBatteryOptimizations.request();
            await _refreshAutoState();
          },
          child: Text(L.t('perm_open_set'))),
        TextButton(onPressed: () => Navigator.pop(context), child: Text(L.t('locguide_close'))),
      ],
    ));
    await _refreshAutoState();
  }

  bool get _locked => impostazioniBloccate();

  void _licenza(BuildContext context) {
    showDialog(context: context, builder: (ctx) => AlertDialog(
      title: Text(L.t('donate_gh')),
      content: SingleChildScrollView(child: Text(L.t('lic_testo'), style: const TextStyle(fontSize: 13, height: 1.45))),
      actions: [

        AnimatedBuilder(animation: appState, builder: (_, __) => TextButton(
          onPressed: _locked ? null : () async { final u = Uri.parse(kGithubUrl); if (await canLaunchUrl(u)) launchUrl(u, mode: LaunchMode.externalApplication); },
          child: Text(L.t('lic_apri')))),
        TextButton(onPressed: () => Navigator.pop(ctx), child: Text(L.t('chiudi'))),
      ]));
  }

  Future<void> _esportaTragitti() async {
    final scelta = await showDialog<String>(context: context, builder: (ctx) => SimpleDialog(
      title: Text(L.t('exp_title')),
      children: [
        for (final k in ['exp_mese', 'exp_3mesi', 'exp_anno', 'exp_tutto', 'exp_scegli'])
          SimpleDialogOption(onPressed: () => Navigator.pop(ctx, k),
            child: Padding(padding: const EdgeInsets.symmetric(vertical: 6), child: Text(L.t(k), style: const TextStyle(fontSize: 15)))),
      ]));
    if (scelta == null || !mounted) return;
    final ora = DateTime.now();
    int da = 0; int a = ora.millisecondsSinceEpoch;

    int indietro(int mesi) {
      final ultimo = DateTime(ora.year, ora.month - mesi + 1, 0).day;
      return DateTime(ora.year, ora.month - mesi, ora.day > ultimo ? ultimo : ora.day).millisecondsSinceEpoch;
    }
    switch (scelta) {
      case 'exp_mese':  da = indietro(1); break;
      case 'exp_3mesi': da = indietro(3); break;
      case 'exp_anno':  da = indietro(12); break;
      case 'exp_tutto': da = 0; break;
      case 'exp_scegli':

        final mesi = <DateTime>[for (var k = 0; k < 24; k++) DateTime(ora.year, ora.month - k, 1)];
        final daMese = await _sceltaMese(L.t('exp_da'), mesi);
        if (daMese == null || !mounted) return;
        final aMese = await _sceltaMese(L.t('exp_a'), mesi.where((m) => !m.isBefore(daMese)).toList());
        if (aMese == null) return;
        da = daMese.millisecondsSinceEpoch;
        a = DateTime(aMese.year, aMese.month + 1, 1).millisecondsSinceEpoch - 1;
        break;
    }
    final ok = await DriveChannel.esportaTragitti(da, a);
    if (!ok && mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(L.t('exp_err'))));
  }

  Future<DateTime?> _sceltaMese(String titolo, List<DateTime> mesi) {
    final it = AppSettings.language == 'it';
    const nomiIt = ['gennaio','febbraio','marzo','aprile','maggio','giugno','luglio','agosto','settembre','ottobre','novembre','dicembre'];
    const nomiEn = ['January','February','March','April','May','June','July','August','September','October','November','December'];
    return showDialog<DateTime>(context: context, builder: (ctx) => SimpleDialog(
      title: Text(titolo),
      children: [
        for (final m in mesi) SimpleDialogOption(onPressed: () => Navigator.pop(ctx, m),
          child: Text('${(it ? nomiIt : nomiEn)[m.month - 1]} ${m.year}', style: const TextStyle(fontSize: 15))),
      ]));
  }

  Future<void> _azzeraTragitti() async {
    final scelta = await showDialog<String>(context: context, builder: (ctx) => AlertDialog(
      title: Text(L.t('reset2_title')), content: Text(L.t('reset2_body')),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx, 'annulla'), child: Text(L.t('reset_cancel'))),
        TextButton(onPressed: () => Navigator.pop(ctx, 'esporta'), child: Text(L.t('reset2_export'))),
        TextButton(onPressed: () => Navigator.pop(ctx, 'azzera'),
          style: TextButton.styleFrom(foregroundColor: Colors.red), child: Text(L.t('reset_btn'))),
      ]));
    if (!mounted) return;
    if (scelta == 'esporta') { await _esportaTragitti(); return; }
    if (scelta != 'azzera') return;

    final elimina = await showDialog<bool>(context: context, builder: (ctx) => AlertDialog(
      title: Text(L.t('reset3_title')), content: Text(L.t('reset3_body')),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(L.t('reset3_keep'))),
        TextButton(onPressed: () => Navigator.pop(ctx, true),
          style: TextButton.styleFrom(foregroundColor: Colors.red), child: Text(L.t('reset3_del'))),
      ]));
    final ok = await DriveChannel.azzeraTragitti(elimina != true);
    if (ok) {
      await AppSettings.reload();
      final d = DateTime.now();
      await AppSettings.setLastReset('${d.day.toString().padLeft(2,"0")}/${d.month.toString().padLeft(2,"0")}/${d.year}');
    }
    if (mounted) setState(() {});
  }

  String? _aperto;
  final Map<String, GlobalKey> _chiavi = {};

  void _apri(String id) {
    setState(() => _aperto = _aperto == id ? null : id);
    if (_aperto == null) return;

    Future.delayed(const Duration(milliseconds: 260), () {
      if (!mounted || _aperto != id) return;
      final ctx = _chiavi[id]?.currentContext;
      if (ctx == null) return;
      final box = ctx.findRenderObject();
      final mq = MediaQuery.of(context);
      final visibile = mq.size.height - mq.padding.vertical - kToolbarHeight;
      final ciSta = box is RenderBox && box.hasSize && box.size.height < visibile;
      Scrollable.ensureVisible(ctx, alignment: ciSta ? 0.5 : 0.0,
          duration: const Duration(milliseconds: 250), curve: Curves.easeOut);
    });
  }

  Widget _gruppo(String id, String titolo, Color colore, IconData icona, List<Widget> righe) {
    final aperto = _aperto == id;
    return Card(
      key: _chiavi.putIfAbsent(id, () => GlobalKey()),
      margin: const EdgeInsets.symmetric(vertical: 5),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14),
          side: BorderSide(color: Colors.grey.withOpacity(0.35), width: 1)),
      clipBehavior: Clip.antiAlias,
      child: Column(children: [
        InkWell(onTap: () => _apri(id), child: Padding(
          padding: const EdgeInsets.fromLTRB(14, 12, 14, 12),
          child: Row(children: [
            CircleAvatar(radius: 18, backgroundColor: colore, child: Icon(icona, size: 20, color: glifoSu(colore))),
            const SizedBox(width: 14),
            Expanded(child: Text(titolo, style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w600))),
            AnimatedRotation(turns: aperto ? 0.5 : 0.0, duration: const Duration(milliseconds: 200),
                child: const Icon(Icons.expand_more)),
          ]))),
        AnimatedSize(
          duration: const Duration(milliseconds: 220), curve: Curves.easeOut, alignment: Alignment.topCenter,
          child: aperto
              ? Column(children: [
                  Divider(height: 1, thickness: 0.6, color: Colors.grey.withOpacity(0.25)),
                  ...righeConLinee(righe),
                  const SizedBox(height: 4),
                ])
              : const SizedBox(width: double.infinity)),
      ]),
    );
  }

  List<Widget> _righeAvvio() {
    final a = _auto;
    final paused  = a?['paused'] as bool? ?? false;
    final guardia = a?['guardia'] as int? ?? 0;
    final reason  = a?['reason'] as String? ?? '';
    final running = a?['running'] as bool? ?? false;
    final stale   = a?['stale'] as bool? ?? false;
    final driving = a?['driving'] as bool? ?? false;
    final gpsOn    = a?['gpsOn'] as bool? ?? true;
    final hibernOk = a?['hibernOk'] as bool? ?? true;
    String stato; Color colore; String? spiega;
    if (a == null) {
      stato = '…'; colore = Colors.grey; spiega = null;
    } else if (!gpsOn) {
      stato = L.t('gps_disabled'); colore = Colors.red; spiega = L.t('auto_t_gps');
    } else if (driving) {
      stato = L.t('auto_driving'); colore = kEmerald; spiega = L.t('auto_driving_sub');
    } else if (stale || (!running && !paused)) {

      final ageMs = a['beatAgeMs'] as int? ?? -1;
      String? quanto;
      if (ageMs > 5 * 60 * 1000) {
        final min = ageMs ~/ 60000;
        quanto = min >= 120 ? '${min ~/ 60} ore' : (min >= 60 ? '1 ora e ${min % 60} min' : '$min min');
      }
      stato = L.t('auto_ko'); colore = Colors.red;
      spiega = quanto == null ? L.t('auto_ko_sub') : '${L.t('spento_da').replaceAll('{T}', quanto)}\n${L.t('auto_ko_sub')}';
    } else if (paused) {
      stato = L.t(reason == 'battery' ? 'auto_batt' : 'auto_temp'); colore = Colors.orange; spiega = null;
    } else if (guardia == 1) {

      stato = L.t(reason == 'temp' ? 'auto_risp_temp' : 'auto_risp_batt'); colore = kEmerald; spiega = L.t('auto_risp_sub');
    } else {
      stato = L.t('auto_on'); colore = kVerdeStato; spiega = L.t('auto_on_sub');
    }
    return [
      Riga(titolo: L.t('h_avvio'), info: spiega,
        destra: TextButton(onPressed: _locked ? null : _runAutoTest,
            child: Text(L.t('h_prova'), style: const TextStyle(fontWeight: FontWeight.w600))),
        sotto: Text(stato, style: TextStyle(fontSize: 13.5, color: colore, fontWeight: FontWeight.w600))),
      if (!hibernOk) Riga(titolo: L.t('auto_hibern_title'), info: L.t('auto_t_hibern'),
        destra: const Icon(Icons.chevron_right, color: Colors.orange),
        abilitata: !_locked,
        onTap: () async { await openAppSettings(); await _refreshAutoState(); }),
    ];
  }

  Future<void> _inviaRapporto() async {
    if (await DriveChannel.logSize() <= 0) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(L.t('log_empty'))));
      return;
    }

    if (!mounted) return;
    final ok = await showDialog<bool>(context: context, builder: (ctx) => AlertDialog(
      title: Text(L.t('rap_t'), style: const TextStyle(fontSize: 16)),
      content: Text(L.t('rap_testo'), style: const TextStyle(fontSize: 14, height: 1.4)),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(L.t('annulla'))),
        TextButton(onPressed: () => Navigator.pop(ctx, true), child: Text(L.t('rap_invia'))),
      ]));
    if (ok != true) return;
    final oggi = DateTime.now();
    final build = await DriveChannel.appBuild();
    final nome = 'pharos-pacchetto-v$kVersion+$build-'
        '${oggi.year}${oggi.month.toString().padLeft(2,'0')}${oggi.day.toString().padLeft(2,'0')}'
        '-${oggi.hour.toString().padLeft(2,'0')}${oggi.minute.toString().padLeft(2,'0')}.zip';
    final oggetto = '${L.t('log_subject')} v$kVersion+$build';
    if (await DriveChannel.shareBundle('', nome, oggetto)) return;

    final testo = await DriveChannel.logRead();
    final nomeRipiego = nome.replaceAll('.zip', '-solo-diario.txt');
    try {
      final dir = await getTemporaryDirectory();
      final file = await File('${dir.path}/$nomeRipiego').writeAsString(testo);
      await Share.shareXFiles([XFile(file.path)], subject: oggetto, text: oggetto);
    } catch (_) {
      Share.share(testo, subject: oggetto);
    }
  }

  Future<void> _preventivo() async {
    final u = Uri(scheme: 'mailto', path: kPharosMail, query: 'subject=${Uri.encodeComponent(L.t('pro_oggetto'))}');
    var aperto = false;
    try { aperto = await launchUrl(u, mode: LaunchMode.externalApplication); } catch (_) { aperto = false; }
    if (aperto || !mounted) return;
    await showDialog<void>(context: context, builder: (ctx) => AlertDialog(
      title: Text(L.t('pro_t'), style: const TextStyle(fontSize: 16)),
      content: Column(mainAxisSize: MainAxisSize.min, crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text(L.t('pro_nessuna_posta'), style: const TextStyle(fontSize: 14, height: 1.4)),
        const SizedBox(height: 10),
        SelectableText(kPharosMail, style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
      ]),
      actions: [
        TextButton(onPressed: () async {
          await Clipboard.setData(const ClipboardData(text: kPharosMail));
          if (ctx.mounted) Navigator.pop(ctx);
          if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(L.t('pro_copiato'))));
        }, child: Text(L.t('pro_copia'))),
        TextButton(onPressed: () => Navigator.pop(ctx), child: Text(L.t('chiudi'))),
      ]));
  }

  Widget _cartaSostieni() {
    Widget fatto(IconData icona, String testo) => Padding(padding: const EdgeInsets.only(top: 8), child: Row(
      crossAxisAlignment: CrossAxisAlignment.start, children: [
        Icon(icona, size: 20, color: kGrpSostieni),
        const SizedBox(width: 10),
        Expanded(child: Text(testo, style: const TextStyle(fontSize: 14.5, height: 1.35))),
      ]));
    return Padding(padding: const EdgeInsets.fromLTRB(16, 12, 16, 14), child: Column(
      crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text(L.t('sost_titolo'), style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700, height: 1.3)),
        const SizedBox(height: 8),
        Text(L.t('sost_testo'), style: const TextStyle(fontSize: 14.5, height: 1.45)),
        const SizedBox(height: 16),
        SizedBox(width: double.infinity, child: FilledButton.icon(
          style: FilledButton.styleFrom(backgroundColor: kGold, foregroundColor: glifoSu(kGold),
              padding: const EdgeInsets.symmetric(vertical: 14),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12))),
          onPressed: _locked ? null : () => _apriLink(kDonateUrl),
          icon: const Icon(Icons.local_cafe),
          label: FittedBox(fit: BoxFit.scaleDown, child: Text(L.t('sost_btn'), maxLines: 1,
              style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700))))),
        const SizedBox(height: 8),
        Text(L.t('sost_nota'), style: TextStyle(fontSize: 12.5, color: Colors.grey.shade600)),
      ]));
  }

  Future<void> _apriLink(String url) async {
    final u = Uri.parse(url);
    if (await canLaunchUrl(u)) launchUrl(u, mode: LaunchMode.externalApplication);
  }

  Widget _scelte<T>(List<MapEntry<T, String>> voci, T scelto, Future<void> Function(T)? cambia) => SegmentedButton<T>(
    segments: [for (final v in voci) ButtonSegment<T>(value: v.key, label: FittedBox(fit: BoxFit.scaleDown,
        child: Text(v.value, maxLines: 1, softWrap: false, style: const TextStyle(fontSize: 14))))],
    selected: {scelto},
    showSelectedIcon: false,
    expandedInsets: EdgeInsets.zero,
    style: const ButtonStyle(visualDensity: VisualDensity.compact,
        padding: WidgetStatePropertyAll(EdgeInsets.symmetric(horizontal: 6, vertical: 8))),
    onSelectionChanged: cambia == null ? null : (v) async { await cambia(v.first); if (mounted) setState(() {}); },
  );

  @override
  Widget build(BuildContext context) {
    final avv = AppSettings.avvisi;
    final maturo = (_faseA?['maturita'] as String?) == 'MATURO';
    return Scaffold(
      appBar: AppBar(title: Text(L.t('set_t')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: SingleChildScrollView(padding: const EdgeInsets.fromLTRB(14, 14, 14, 32), child: Column(children: [

        if (_locked) Container(margin: const EdgeInsets.only(bottom: 10),
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(color: Colors.orange.withOpacity(0.1), borderRadius: BorderRadius.circular(12), border: Border.all(color: Colors.orange.withOpacity(0.3))),
          child: Row(children: [const Icon(Icons.lock, color: Colors.orange, size: 18), const SizedBox(width: 8), Expanded(child: Text(L.t('set_locked_msg'), style: const TextStyle(color: Colors.orange, fontSize: 13)))])),

        _gruppo('protezione', L.t('grp_protezione'), kGrpProtezione, Icons.shield_outlined, [
          Riga(titolo: L.t('g_soglia'), info: L.t('set_thresh_sub'), abilitata: !_locked,
            sotto: _scelte<int>(const [MapEntry(10, '10'), MapEntry(20, '20'), MapEntry(30, '30')], AppSettings.threshold,
                _locked ? null : (v) => AppSettings.setThreshold(v))),
          Riga(titolo: L.t('g_fine'), info: L.t('set_unlock_sub'), abilitata: !_locked,
            sotto: _scelte<int>(const [MapEntry(3, '3 min'), MapEntry(5, '5 min'), MapEntry(10, '10 min')], AppSettings.unlockMinutes,
                _locked ? null : (v) => AppSettings.setUnlockMinutes(v))),

          Riga(titolo: L.t('g_blocco'), info: L.t('set_lock_sub'), abilitata: !_locked,
            destra: Switch.adaptive(value: AppSettings.lockSettings, activeColor: kEmerald,
              onChanged: _locked ? null : (v) async { await AppSettings.setLockSettings(v); if (mounted) setState(() {}); })),

          Riga(titolo: L.t('g_ia'), info: L.t('set_ia_sub'), abilitata: !_locked,
            destra: Switch.adaptive(value: AppSettings.assistentiIA, activeColor: kEmerald,
              onChanged: _locked ? null : (v) async {
                if (v) {
                  final ok = await showDialog<bool>(context: context, builder: (ctx) => AlertDialog(
                    title: Text(L.t('set_ia'), style: const TextStyle(fontSize: 16)),
                    content: Text(L.t('set_ia_avviso'), style: const TextStyle(fontSize: 14, height: 1.45)),
                    actions: [
                      TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(L.t('annulla'))),
                      TextButton(onPressed: () => Navigator.pop(ctx, true),
                        style: TextButton.styleFrom(foregroundColor: kEmerald), child: Text(L.t('set_ia_ok'))),
                    ]));
                  if (ok != true) return;
                }
                await AppSettings.setAssistentiIA(v);
                if (mounted) setState(() {});
              })),
          ..._righeAvvio(),
        ]),

        _gruppo('avvisi', L.t('grp_avvisi'), kGrpAvvisi, Icons.record_voice_over_outlined, [
          Riga(titolo: L.t('g_modo'), abilitata: !_locked,
            info: avv == 'suoni' ? '${L.t('set_avvisi_sub')}\n\n${L.t('avv_suoni_sub')}' : L.t('set_avvisi_sub'),
            sotto: _scelte<String>([MapEntry('voce', L.t('avv_voce')), MapEntry('suoni', L.t('avv_suoni')), MapEntry('nessuno', L.t('avv_nessuno'))],
                avv, _locked ? null : (v) => AppSettings.setAvvisi(v))),
          if (avv != 'nessuno') Riga(titolo: avv == 'voce' ? L.t('set_voice_rate') : L.t('avv_vol'), abilitata: !_locked,
            sotto: Row(children: [
              Icon(avv == 'voce' ? Icons.slow_motion_video : Icons.volume_down, color: Colors.grey, size: 20),
              Expanded(child: Slider(

                value: (avv == 'voce' ? AppSettings.voiceRate.clamp(80, 120) : AppSettings.suoniVol.clamp(10, 100)).toDouble(),
                min: avv == 'voce' ? 80 : 10,
                max: avv == 'voce' ? 120 : 100,
                divisions: avv == 'voce' ? 8 : 9,
                activeColor: kEmerald,
                label: avv == 'voce' ? '${(AppSettings.voiceRate / 100).toStringAsFixed(2)}x' : '${AppSettings.suoniVol}%',
                onChanged: _locked ? null : (v) async {
                  if (avv == 'voce') { await AppSettings.setVoiceRate(v.round()); } else { await AppSettings.setSuoniVol(v.round()); }
                  if (mounted) setState(() {});
                },

                onChangeEnd: _locked ? null : (v) => avv == 'voce'
                    ? DriveChannel.testVoice(v.round()) : DriveChannel.testSuono(v.round(), true),
              )),
              Icon(avv == 'voce' ? Icons.speed : Icons.volume_up, color: Colors.grey, size: 20),
            ])),

          Riga(titolo: L.t('g_quali'), destra: kFreccia,
            onTap: () async {
              await Navigator.push(context, MaterialPageRoute(builder: (_) => const AvvisiScreen()));
              if (mounted) setState(() {});
            }),
        ]),

        _gruppo('tragitti', L.t('grp_tragitti'), kGrpTragitti, Icons.history, [

          Riga(titolo: L.t('h_tragitti'), destra: kFreccia, abilitata: !_locked,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const TragittiScreen()))),
          Riga(titolo: L.t('exp_tile'), info: L.t('exp_tile_sub'), abilitata: !_locked,
            destra: const Icon(Icons.picture_as_pdf_outlined, color: Colors.grey), onTap: _esportaTragitti),
          Riga(titolo: L.t('set_reset_all'), abilitata: !_locked,
            destra: const Icon(Icons.delete_outline, color: Colors.grey), onTap: _azzeraTragitti),
        ]),

        _gruppo('esperienza', L.t('grp_telefono'), kGrpEsperienza, Icons.psychology_outlined, [
          Riga(titolo: L.t('g_imparato'),
            destra: Row(mainAxisSize: MainAxisSize.min, children: [
              if (_faseA != null) Text(maturo ? L.t('g_maturo') : L.t('g_impara'),
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: maturo ? kVerdeStato : kGold)),
              kFreccia,
            ]),
            onTap: () async {
              await Navigator.push(context, MaterialPageRoute(builder: (_) => const ApprendimentoScreen()));
              _caricaFaseA();
            }),
          Riga(titolo: L.t('set_cammino'), destra: kFreccia,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const CamminoScreen()))),

          if (kProvaPasso && gVersionePlay == false) Riga(
            titolo: AppSettings.language == 'it' ? 'Prova passo (misura)' : 'Step test (measurement)',
            info: AppSettings.language == 'it'
                ? 'Registra i sensori durante una camminata, per verificare il conteggio dei passi. Solo nella versione di prova.'
                : 'Records the sensors during a walk, to check the step count. Test version only.',
            destra: kFreccia, abilitata: !_locked,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const ProvaPassoScreen()))),
        ]),

        _gruppo('aspetto', L.t('grp_aspetto'), kGrpAspetto, Icons.palette_outlined, [
          Riga(titolo: L.t('set_name'), abilitata: !_locked,
            sotto: Row(children: [
              Expanded(child: TextField(controller: _name, enabled: !_locked,
                decoration: InputDecoration(hintText: L.t('set_name_hint'), isDense: true),
                style: const TextStyle(fontSize: 15), textInputAction: TextInputAction.done,
                onSubmitted: (v) async { await appState.setUserName(v.trim()); if (mounted) FocusScope.of(context).unfocus(); })),
              IconButton(icon: const Icon(Icons.check, color: kEmerald),
                onPressed: _locked ? null : () async { await appState.setUserName(_name.text.trim()); if (mounted) FocusScope.of(context).unfocus(); }),
            ])),
          Riga(titolo: L.t('set_lang'), abilitata: !_locked,
            sotto: _scelte<String>(const [MapEntry('it', 'Italiano'), MapEntry('en', 'English')],
                AppSettings.language == 'en' ? 'en' : 'it', _locked ? null : (v) => appState.setLanguage(v))),
          Riga(titolo: L.t('set_dark'), abilitata: !_locked,
            destra: Switch.adaptive(value: AppSettings.darkMode, activeColor: kEmerald,
              onChanged: _locked ? null : (v) async { await appState.setDarkMode(v); if (mounted) setState(() {}); })),
        ]),

        _gruppo('leggere', L.t('grp_leggere'), kGrpLeggere, Icons.menu_book_outlined, [
          Riga(titolo: L.t('set_manual'), destra: kFreccia,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const ManualScreen()))),
          Riga(titolo: L.t('set_philosophy'), destra: kFreccia,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const PhilosophyScreen()))),
          Riga(titolo: L.t('set_disclaimer'), destra: kFreccia,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const DisclaimerScreen()))),
          Riga(titolo: L.t('set_onb'), destra: kFreccia, abilitata: !_locked,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const OnboardingScreen(fromSettings: true)))),
        ]),

        _gruppo('progetto', L.t('grp_progetto'), kGrpProgetto, Icons.flag_outlined, [
          Riga(titolo: L.t('share_t'), destra: kFreccia, abilitata: !_locked,
            onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => const CondividiScreen()))),

          Riga(titolo: L.t('set_rate'), destra: const Icon(Icons.open_in_new, color: Colors.grey, size: 20), abilitata: !_locked,
            onTap: () => _apriLink(kPlayUrl)),

          Riga(titolo: L.t('donate_gh'), destra: kFreccia, onTap: () => _licenza(context)),
          Riga(titolo: L.t('set_log'), abilitata: !_locked,
            info: _logRighe > 0 ? '${L.t('set_log_sub')}\n\n$_logRighe ${L.t('log_lines')}' : L.t('set_log_sub'),
            destra: const Icon(Icons.ios_share, color: Colors.grey, size: 20), onTap: _inviaRapporto),

          Riga(titolo: L.t('pro_t'), info: L.t('pro_sub'), abilitata: !_locked,
            sotto: Align(alignment: Alignment.centerLeft, child: TextButton(
              onPressed: _locked ? null : _preventivo,
              child: Text(L.t('pro_btn'), style: const TextStyle(fontWeight: FontWeight.w600))))),
        ]),

        _gruppo('sostieni', L.t('sost_t'), kGrpSostieni, Icons.local_cafe_outlined, [_cartaSostieni()]),

        const SizedBox(height: 24),
        Row(mainAxisAlignment: MainAxisAlignment.center, children: [
          const Text('Φ', style: TextStyle(color: kGold, fontSize: 13, fontWeight: FontWeight.w300)),
          const SizedBox(width: 6),
          Flexible(child: Text(etichettaVersione(), textAlign: TextAlign.center,
              style: TextStyle(fontSize: 11, color: Colors.grey.shade500))),
        ]),
        const SizedBox(height: 16),
      ]))),
    );
  }
}

class PhilosophyScreen extends StatelessWidget {
  const PhilosophyScreen({super.key});

  static const _it = [
    ['Etica e rispetto, prima di tutto',
     'Prima della tecnologia vengono l\'etica e il rispetto: per la vita, per chi condivide con noi la strada, per la libertà di ognuno di scegliere consapevolmente. Ogni riga di Φάρος nasce da questo fondamento — la tecnica è solo il modo in cui lo mettiamo in pratica.'],
    ['L\'attenzione alla guida',
     'Un\'occhiata di un secondo a una notifica, a 90 km/h, vuol dire percorrere 25 metri senza guardare la strada. Φάρος nasce da qui: non per punire, ma per togliere la tentazione alla radice, in silenzio.'],
    ['La distrazione vale anche per me',
     'Pensiamo spesso che la distrazione riguardi gli altri. Guardiamo come guidano loro, non come guidiamo noi.\n\nΦάρος nasce da un dubbio scomodo, quasi metacognitivo: quello verso l\'eccessiva fiducia che abbiamo in noi stessi. Nell\'illusione di avere sempre il controllo, riflessi pronti, un attimo di margine in più — proprio quando quel margine, in realtà, non c\'è.\n\nRiconoscerlo non è debolezza. È il primo passo onesto: cominciare da sé.'],
    ['La libertà dai social',
     'Le app sono progettate per catturare la tua attenzione, ovunque tu sia. Φάρος non ti giudica: semplicemente, mentre guidi, restituisce quell\'attenzione alla strada. Non è una rinuncia — è una liberazione temporanea. All\'arrivo, tutto torna come prima.'],
    ['Riappropriarsi del tempo',
     'Una telefonata, invece di un messaggio vocale lasciato di corsa. Il tempo di riflettere, prima di affidare alle parole un pensiero non ancora maturato.\n\nRiunioni in sottofondo, videochiamate in auto, in moto, in bicicletta — sempre connessi, sempre altrove, sempre più veloci. Ma perché?\n\nΦάρος non ha la pretesa di rispondere. Ha solo il coraggio di fare una domanda, in un momento in cui nessuno se la pone più: ne abbiamo davvero bisogno?'],
    ['Guida e ascolto',
     'Il criterio che decide cosa resta libero durante la guida è semplice: resta libero ciò che serve alla guida o si usa ascoltando, aspetta il tuo arrivo ciò che chiede gli occhi. Musica e podcast accompagnano il viaggio senza rubare lo sguardo; social, messaggi e video lo pretendono. Per questo navigatori e app da ascoltare restano liberi, mentre il resto attende il tuo arrivo.'],
    ['La tecnologia calma',
     'Mark Weiser, padre dell\'informatica ubiqua, scrisse: "Le tecnologie più profonde sono quelle che scompaiono. Si intrecciano nel tessuto della vita quotidiana fino a diventarne indistinguibili." Φάρος segue questa via: parte da sola, lavora in silenzio, si ferma quando non serve. Non chiede attenzione, non manda notifiche inutili, non pretende nulla. La migliore tecnologia è quella che non si nota.'],
    ['Prima le persone',
     'Ogni scelta di Φάρος — il blocco che resiste ai semafori, la voce che evita di farti guardare lo schermo, i navigatori liberi, le chiamate e le app di emergenza escluse dal blocco — nasce da un unico principio: prima le persone, poi tutto il resto.'],
    ['Le tre assenze',
     'Φάρος è fatta anche di ciò che NON c\'è. Nessuna pubblicità: la tua attenzione non è in vendita. Nessuna sorveglianza: non ti guardiamo, e ciò che Φάρος impara resta sul tuo telefono. Nessun segreto: il codice è aperto, perché la fiducia si prova, non si chiede.'],
    ['Accanto alle auto moderne',
     'Le auto più recenti monitorano lo sguardo del conducente e avvisano quando è già distratto. Φάρος agisce prima: toglie la tentazione alla radice, così la notifica non arriva nemmeno. E funziona su tutte le auto che quei sistemi non li hanno — la grande maggioranza, oggi e per molti anni ancora. Non è un\'alternativa: è un alleato che arriva prima.'],
    ['Il codice aperto è la prova',
     'Un\'app che vede il tuo traffico dati non deve chiederti fiducia: deve dartene la prova. Il codice sorgente pubblico è quella prova. Non «fidati di noi», ma «verifica tu stesso» — chiunque può leggere ogni riga e confermare che Φάρος fa solo ciò che promette.'],
    ['L\'imprecisione è discrezione',
     'I numeri di Φάρος sono stime. Non registriamo il percorso, non correggiamo la rotta come un navigatore, usiamo il GPS al minimo indispensabile. Quella piccola imprecisione non è un difetto: è la firma visibile della nostra discrezione. Un\'app che ti desse i chilometri al metro ti starebbe seguendo passo passo.'],
    ['Quando guiderà lei',
     'Un giorno, forse, non guideremo più noi. Diventeremo passeggeri — fissi su uno schermo, lo sguardo mai fuori dal finestrino.\n\nAnche allora, forse ancora di più, servirà qualcosa che fermi il flusso continuo dei dati e ci restituisca ciò che rischiamo di perdere: l\'attenzione, la riflessione, lo sguardo sul mondo.\n\nUn faro non smette di fare luce solo perché le navi hanno imparato a navigare da sole.'],
    ['Il faro',
     'Un faro non insegue nessuno, non suona, non pretende. Sta sulla sua roccia e fa luce, per chi naviga. Chi vuole, la usa. Φάρος porta questo nome perché vuole essere esattamente questo: una luce fissa e discreta sulla rotta di chi ami, perché arrivi.'],
  ];

  static const _en = [
    ['Ethics and respect, above all',
     'Before technology come ethics and respect: for life, for those who share the road with us, for everyone\'s freedom to choose consciously. Every line of Φάρος is born from this foundation — the technology is merely how we put it into practice.'],
    ['Attention to the road',
     'A one-second glance at a notification, at 90 km/h, means travelling 25 metres without looking at the road. Φάρος was born here: not to punish, but to remove temptation at the root, silently.'],
    ['Distraction applies to me too',
     'We often think distraction is something that applies to others. We watch how they drive, not how we drive.\n\nΦάρος is born from an uncomfortable doubt, almost metacognitive: doubt toward the excessive trust we place in ourselves. In the illusion of always being in control, reflexes ready, one extra moment of margin — precisely when that margin, in reality, isn\'t there.\n\nRecognizing this isn\'t weakness. It is the first honest step: starting with yourself.'],
    ['Freedom from social media',
     'Apps are designed to capture your attention, wherever you are. Φάρος does not judge you: it simply returns that attention to the road while you drive. It is not a sacrifice — it is a temporary liberation. Upon arrival, everything returns as before.'],
    ['Reclaiming our time',
     'A phone call, instead of a voice message left in a hurry. The time to reflect, before entrusting words to a thought not yet fully formed.\n\nMeetings in the background, video calls in the car, on a motorcycle, on a bicycle — always connected, always elsewhere, always faster. But why?\n\nΦάρος doesn\'t claim to have the answer. It only has the courage to ask a question, at a time when almost no one asks it anymore: do we really need all this?'],
    ['Driving and listening',
     'The criterion deciding what stays free while driving is simple: what serves the driving or is used by listening stays free, what demands your eyes waits for your arrival. Music and podcasts accompany the journey without stealing your gaze; social media, messages and video demand it. This is why navigation and listening apps stay free, while the rest waits for your arrival.'],
    ['Calm technology',
     'Mark Weiser, the father of ubiquitous computing, wrote: "The most profound technologies are those that disappear. They weave themselves into the fabric of everyday life until they are indistinguishable from it." Φάρος follows this path: it starts by itself, works in silence, stops when no longer needed. It asks for no attention, sends no useless notifications, demands nothing. The best technology is the one you never notice.'],
    ['People first',
     'Every choice in Φάρος — the block that survives red lights, the voice that keeps your eyes off the screen, navigation apps left free, calls and emergency apps excluded from the block — stems from a single principle: people first, everything else after.'],
    ['The three absences',
     'Φάρος is also made of what is NOT there. No advertising: your attention is not for sale. No surveillance: we do not watch you, and what Φάρος learns stays on your phone. No secrets: the code is open, because trust is proven, not requested.'],
    ['Alongside modern cars',
     'The newest cars monitor the driver\'s gaze and warn when distraction has already begun. Φάρος acts earlier: it removes temptation at the root, so the notification does not even arrive. And it works on all the cars that lack those systems — the vast majority, today and for many years to come. It is not an alternative: it is an ally that arrives first.'],
    ['Open code is the proof',
     'An app that sees your data traffic should not ask for your trust: it should give you proof. The public source code is that proof. Not «trust us», but «verify it yourself» — anyone can read every line and confirm that Φάρος does only what it promises.'],
    ['Imprecision is discretion',
     'Φάρος\'s numbers are estimates. We do not record your route, we do not correct your path like a navigator, we use GPS to the bare minimum. That small imprecision is not a flaw: it is the visible signature of our discretion. An app that gave you kilometres to the metre would be following your every step.'],
    ['When the car drives itself',
     'One day, perhaps, we won\'t be the ones driving anymore. We\'ll become passengers — eyes fixed on a screen, never looking out the window.\n\nEven then, perhaps even more so, something will be needed to stop the constant flow of data and give back what we risk losing: attention, reflection, a view of the world.\n\nA lighthouse doesn\'t stop giving light just because the ships have learned to sail on their own.'],
    ['The lighthouse',
     'A lighthouse chases no one, makes no sound, demands nothing. It stands on its rock and gives light, for those who sail. Whoever wants to, uses it. Φάρος bears this name because it wants to be exactly that: a steady, discreet light on the route of those you love, so that they arrive.'],
  ];

  @override
  Widget build(BuildContext context) {
    final it = AppSettings.language == 'it';
    final dark = Theme.of(context).brightness == Brightness.dark;
    final sections = it ? _it : _en;
    return Scaffold(
      appBar: AppBar(title: Text(L.t('set_philosophy')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: ListView(padding: const EdgeInsets.fromLTRB(20, 24, 20, 48), children: [
        Center(child: Column(children: [
          const LighthouseIcon(size: 52),
          const SizedBox(height: 10),
          Text('Φάρος', style: TextStyle(fontSize: 24, fontWeight: FontWeight.w300, letterSpacing: 2, color: dark ? Colors.white : const Color(0xFF073A24))),
          const SizedBox(height: 4),
          Text(it ? 'faro — luce per chi naviga' : 'lighthouse — light for those who sail',
            style: TextStyle(fontSize: 12, fontStyle: FontStyle.italic, color: Colors.grey.shade500)),
        ])),
        const SizedBox(height: 28),
        ...sections.map((sec) => Padding(padding: const EdgeInsets.only(bottom: 24), child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(sec[0], style: TextStyle(fontSize: 17, fontWeight: FontWeight.bold, color: dark ? kEmeraldLt : kEmerald)),
          const SizedBox(height: 8),
          Text(sec[1], style: TextStyle(fontSize: 15, height: 1.55, color: dark ? Colors.white.withOpacity(0.87) : Colors.black87)),
        ]))),

        Container(
          margin: const EdgeInsets.only(top: 4, bottom: 20),
          padding: const EdgeInsets.all(18),
          decoration: BoxDecoration(
            color: kGold.withOpacity(dark ? 0.10 : 0.07),
            borderRadius: BorderRadius.circular(14),
            border: Border.all(color: kGold.withOpacity(0.30)),
          ),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Row(children: [
              Icon(Icons.favorite, size: 17, color: kGold.withOpacity(0.9)),
              const SizedBox(width: 8),
              Text(L.t('thanks_title'), style: TextStyle(fontSize: 15, fontWeight: FontWeight.bold, color: dark ? kEmeraldLt : kEmerald)),
            ]),
            const SizedBox(height: 10),
            Text(L.t('thanks_body'), style: TextStyle(fontSize: 13, height: 1.6, fontStyle: FontStyle.italic, color: dark ? Colors.white.withOpacity(0.85) : Colors.black87)),
          ]),
        ),
        Center(child: Text('Φ', style: TextStyle(color: kGold.withOpacity(0.7), fontSize: 26, fontWeight: FontWeight.w300))),
      ])),
    );
  }
}

class ManualScreen extends StatefulWidget {
  const ManualScreen({super.key});
  @override State<ManualScreen> createState() => _ManualState();

  static const _sectionsIt = [
    ['Cos\'è Φάρος', 'Φάρος interrompe il traffico dati internet mentre guidi, così notifiche e social non ti raggiungono. Restano liberi navigatori, musica e ascolto, chiamate, app di emergenza e alcuni servizi per la strada.\n\nΦάρος riconosce la guida con il GPS e i sensori di movimento del telefono. Ogni telefono è diverso: sensori, GPS e risparmio energetico possono ritardare o impedire il riconoscimento. Per questo Φάρος è un aiuto, non una garanzia.\n\nNon è un dispositivo di sicurezza: aiuta la tua attenzione, non la sostituisce. La responsabilità della guida resta sempre tua.'],
    ['Come capisce che stai guidando', 'Φάρος è sempre in ascolto, anche ad app chiusa, con i sensori di movimento del telefono. Quando il movimento somiglia a quello di un veicolo accende il GPS per pochi secondi e controlla.\n\nIl blocco parte solo quando superi la tua soglia di velocità (10 km/h di serie) e il GPS conferma uno spostamento vero, più grande dell\'incertezza delle posizioni. Se in quel momento stai camminando, il controllo finisce in «falso allarme» e Φάρος lo usa per imparare.\n\nUna sola misura del GPS non basta: nei primi secondi Φάρος la ripete con le proprie letture. Se non si ripete (succede al chiuso, quando il GPS «salta»), la partenza si chiude come «non confermata», in silenzio: non è un tragitto e non viene salvata. Se eri davvero partito, appena l\'auto si muove il controllo riparte da solo.\n\nAprire l\'app non accende il blocco: controlla solo che l\'ascolto automatico sia vivo.'],
    ['Come capisce che sei arrivato', 'La fine del viaggio è il primo tratto a piedi. Quando scendi e cammini, Φάρος riconosce il passo (in mano, in tasca o nella borsa) e ti ridà i dati: dopo 8 o 16 secondi se il passo è molto netto, al più tardi dopo circa 24 secondi. Si decide prima solo se il sobbalzo è più forte del più forte mai dato dalla tua auto, che Φάρος impara da solo in circa un\'ora di guida; finché non l\'ha imparato aspetta sempre i 24 secondi.\n\nPer non scambiare l\'auto per un passo valgono tre leggi: con il GPS buono serve una velocità da pedone; con il GPS perso in marcia, l\'ultima velocità vista doveva già essere da pedone; da fermi, in coda, il passo e la sua armonica devono comparire entrambi con la forza di un corpo che cammina. Se il tuo passo è già stato imparato, un «passo» che somiglia più all\'auto che a te non chiude il viaggio.\n\nSemafori e code NON chiudono il viaggio. Se il cammino non arriva (resti in auto o lasci il telefono a bordo) il viaggio si chiude dopo 15 minuti di sosta, contati da quando il GPS ti ha visto fermo. Il conto è uno solo: continua anche se il GPS si perde e torna; lo azzera solo una ripartenza vera. Senza GPS, prendere il telefono in mano non conta come ripartenza: serve un movimento da veicolo lungo almeno il tempo per fare 100 metri a 10 km/h (36 secondi). In ogni caso una sosta senza nessuna prova di movimento si chiude al più tardi dopo 45 minuti, anche se il GPS va e viene.\n\nPochi passi dall\'auto alla porta? Se il telefono si collega a una rete Wi-Fi dove sono già finiti almeno 2 tuoi viaggi (Φάρος le impara da solo) con l\'auto ferma, il viaggio si chiude appena succede una di due cose: fai qualche passo a piedi, oppure il GPS si perde del tutto perché sei entrato in casa. Il solo Wi-Fi con l\'auto ferma all\'aperto non basta (potrebbe essere un semaforo vicino casa), anche con il telefono in mano. Senza Wi-Fi, o con il Wi-Fi spento, non cambia nulla.'],
    ['A casa, niente GPS', 'Collegato da almeno 40 secondi a una di queste reti d\'arrivo, Φάρος non accende il GPS per controllare i movimenti: dentro la portata del Wi-Fi di casa non si sta guidando. Appena la rete si perde, l\'ascolto torna normale. Le reti che viaggiano con te (l\'hotspot dell\'auto, Android Auto) non valgono mai.'],
    ['In bicicletta', 'In bici il blocco resta attivo come in auto. La pedalata però non chiude il viaggio e non insegna nulla al modello dell\'auto.'],
    ['Schermata principale', 'Dall\'alto in basso, sempre nello stesso ordine:\n• Saluto e una frase.\n• Avvisi: se c\'è qualcosa da sistemare compare UN riquadro, il più importante, con il suo tasto. Risolto quello, compare il successivo (vedi «Gli avvisi»).\n• Velocità: sempre visibile. Con la schermata aperta il GPS si accende solo per mostrarla (anche in treno o da passeggero) e si spegne appena esci; non decide nulla. «—» = GPS spento o permesso negato; «N/A» = velocità troppo incerta o lettura troppo vecchia (non è zero: non si sa).\n• Riquadro di stato: «Modalità automatica attiva» (grigio, da fermo), «Φάρος attiva» (azzurro, in guida: dati bloccati, durata, km), «Rallentando», «Sei arrivato?», «In pausa fino alle HH:MM» (giallo, dopo la barra rossa o il gesto). La ⓘ spiega lo stato e dice com\'è il GPS.\n• Un solo tasto, che cambia con la situazione: «Avvia Φάρος ora» (accende subito il blocco a mano), «Riprendi ora» (dopo la barra rossa o il gesto, riaccende l\'ascolto prima della scadenza), «Fine guida» (premilo quando sei arrivato: i dati tornano subito e l\'ascolto riparte).\n• Barra rossa in basso, durante il blocco: trascina la manopola verso destra per riavere subito i dati. Il blocco si ferma per 15 minuti, poi l\'ascolto automatico riparte da solo, come dopo il gesto d\'emergenza.\n• «I tuoi tragitti»: apre la pagina dei viaggi. Durante la guida non c\'è.\n• In alto: Condividi (QR code e «Invia il link»; bloccato in guida) e l\'ingranaggio delle Impostazioni.\n• «Termina» nella notifica di Φάρος: apre l\'app e chiede conferma. Se confermi, ferma tutto, blocco compreso, e chiude l\'app. L\'ascolto automatico riparte solo quando tocchi di nuovo l\'icona di Φάρος (o riavvii il telefono). Per risparmiare batteria non serve: vedi «Permessi e batteria».\n• Trascina in giù la pagina per aggiornarla.'],
    ['I tuoi tragitti', 'Scegli il periodo (ultimo mese, 3 mesi, anno, tutto, oppure da un mese a un altro): in alto i totali (viaggi, km, ore di guida), sotto i viaggi giorno per giorno con ora, durata, km e velocità massima stimata. Si può solo leggere: esportare e cancellare stanno nelle Impostazioni, gruppo «Tragitti».\n\nIl telefono conserva il dettaglio degli ultimi 500 tragitti. I più vecchi, e quelli cancellati scegliendo «Mantieni», restano solo nei totali di ogni mese, mostrati a parte in «Mesi riassunti».'],
    ['Gli avvisi', 'Gli avvisi compaiono in cima alla schermata principale, UNO alla volta: il più importante. Il titolo dice il fatto, la frase la conseguenza, il tasto porta dove si risolve. Prima ciò che impedisce a Φάρος di partire (rosso): resta finché non è risolto. Poi ciò che la può rallentare (arancione): si chiude con «Ho capito», e quel problema non torna per 7 giorni se resta uguale. Risolto o chiuso un avviso, compare il successivo. Il facoltativo (per esempio il permesso Attività fisica) sta solo nelle Impostazioni. Ciò che Android non lascia verificare non compare: non è un guasto. La voce sparisce da sola quando il problema è risolto.\n\n• Le notifiche arrivano solo per ciò che impedisce a Φάρος di partire, al massimo una al giorno. Unica eccezione, subito: il blocco dati che non si accende durante la guida.\n• Il risparmio energetico del telefono è un problema grave solo se spegne il GPS a schermo spento: Φάρος lo legge dal telefono.\n• «Nessuna rete attiva» (grigio) compare solo senza dati mobili E senza Wi-Fi: è un\'informazione, non un allarme.\n• «Il telefono non lascia ripartire Φάρος»: Φάρος ha MISURATO che dopo l\'accensione Android non l\'ha fatto ripartire (conta il primo segno di vita, non la sola richiesta). Il tasto apre la pagina giusta; se la batteria di Φάρος è con restrizioni propone prima quella. Dopo averla aperta resta una riga «In verifica» fino alla prossima accensione.\n• Riquadro arancione «Ascolto interrotto»: dice QUANDO a parole (stanotte, oggi, ieri…), per quanto e la causa se si conosce (anche «Android si è riavviato da solo», per esempio il riavvio automatico notturno). Sparisce da sola appena Φάρος segue un tragitto. Il tasto «Togli le restrizioni» compare solo se la batteria di Φάρος è davvero con restrizioni.\n• Se togli la notifica di Φάρος dalla tendina, Φάρος la rimette: serve a sapere che è in ascolto.\n• Promemoria: ogni tanto, a fine tragitto, una notifica silenziosa chiede di valutare l\'app o di sostenere il progetto. Mai in guida, mai con «Non disturbare», al massimo una al giorno; poche volte in tutto. Toccala per aprire la pagina, scorrila via per «Non ora». Si spegne dalle impostazioni di Android (canale «Promemoria»).\n• Viola «File di versioni diverse»: solo se l\'app è stata costruita con file sbagliati.\n• Un\'altra VPN prende il posto di quella di Φάρος mentre guidi: una notifica lo dice subito. Toccala e conferma: Android spegne l\'altra VPN e Φάρος riaccende il blocco da sola.\n• Dopo uno spegnimento del telefono il riquadro «Ascolto interrotto» dice l\'ultimo segno di vita di Φάρος, quando il telefono si è riacceso e se Φάρος è ripartita da sola. Se fra le due ore passano più di 15 minuti non dice «è stato spento»: dice che in mezzo Φάρος non era attiva, perché il telefono era spento oppure Android l\'aveva fermata. Basta «Ho capito».\n• Sui telefoni che non fanno ripartire Φάρος dopo l\'accensione (misurato su 3 accensioni di fila) l\'avviso lo dice chiaramente: dopo ogni accensione apri Φάρος.'],
    ['Il gesto d\'emergenza', 'Il gesto d\'emergenza sospende il blocco per 15 minuti. È pensato per le emergenze. Il diario registra ogni uso.\n\nCome si fa: con il blocco attivo, impugna il telefono e scuotilo con forza avanti e indietro, ruotando il polso, per 2–3 secondi. Una vibrazione conferma. Dopo 15 minuti l\'ascolto automatico riparte da solo. La barra rossa nell\'app fa la stessa cosa.\n\nOgni tanto, all\'apertura dell\'app e mai mentre guidi, Φάρος ti chiede se il gesto ti è chiaro e ti dice quando l\'hai usato l\'ultima volta: dopo 30 giorni, poi 60, poi 120. Se usi il gesto o la barra rossa, il conto riparte da 30.\n\nSui Motorola lo stesso movimento può accendere la torcia: è normale.'],
    ['Impostazioni', 'Una pagina sola, con 8 gruppi: Blocco, Avvisi e voce, Tragitti, Esperienza, Aspetto e lingua, Da leggere, Il progetto Φάρος, Sostieni Φάρος. Tocca un titolo per aprirlo: se ne apre uno alla volta, e si porta al centro dello schermo. Dentro, ogni riga ha un titolo corto; la spiegazione è dietro la ⓘ.\n\nIn guida (sopra la tua soglia di velocità, con «Blocco in guida» acceso) si può solo leggere: tutto ciò che cambia un\'impostazione o apre un\'altra app è bloccato. Aprire e chiudere i gruppi e leggere le ⓘ resta sempre possibile.'],
    ['Aspetto e lingua', '• Il tuo nome: come Φάρος ti saluta. ✓ per salvare.\n• Lingua: italiano o inglese; vale per app, voce e notifiche.\n• Tema scuro: acceso o spento.'],
    ['Blocco', '• Soglia (km/h): 10, 20 o 30. Sopra questa velocità parte il blocco.\n• Fine guida dopo: 3, 5 o 10 minuti da fermo prima che compaia «Fine guida».\n• Blocco in guida: sopra la soglia le impostazioni non si toccano.\n• Assistenti IA: lascia collegati Gemini, ChatGPT, Claude, Copilot e NotebookLM, solo per l\'uso a voce e l\'ascolto. Vale dal viaggio successivo.\n• Avvio automatico: dice se l\'ascolto è vivo; «Prova» controlla sensori, permessi, batteria e servizio, e dice cosa sistemare. Se Android può «ibernare» Φάρος compare una riga che porta dove si toglie.\n• Dopo un riavvio del telefono Φάρος deve ripartire da sola. La verifica si fa aprendo l\'app almeno 20 minuti dopo l\'accensione: prima non c\'è abbastanza tempo per giudicare. Se per 3 accensioni di fila non riparte, anche dopo la correzione proposta, l\'avviso dice che su quel telefono l\'avvio va fatto a mano, aprendo Φάρος dopo ogni accensione.\n• Controllo a 360°: se manca qualcosa che serve a Φάρος (posizione, GPS, consenso VPN, ascolto automatico, notifiche, batteria, risparmio energetico) compare un avviso nella schermata principale, con il tasto che porta dove si risolve. Ciò che Android non lascia verificare non compare: non è un guasto.'],
    ['Avvisi e voce', '• Modo: Voce, Suoni o Nessuno. I suoni sono glissandi di pianoforte: scende = dati bloccati, sale = dati ripristinati.\n• La manopola: con la voce regola la velocità, con i suoni il volume; al rilascio senti una prova.\n• Scegli gli avvisi: una pagina con un interruttore per ognuno dei 7 messaggi. In guida «dati bloccati», «dati ripristinati», «arrivo»; in attesa batteria quasi scarica, telefono caldo, batteria al minimo, telefono troppo caldo. Con i suoni, in fondo, «Prova: blocco» e «Prova: sblocco».\n\nSpegnere un messaggio toglie solo la voce o il suono, non quello che Φάρος fa. In «Suoni» i messaggi senza un suono proprio tacciono (resta la notifica). Φάρος tace durante una telefonata (normale o WhatsApp) e con il «Non disturbare» del telefono acceso.'],
    ['Tragitti', '• I tuoi tragitti: la stessa pagina della schermata principale (in guida non si apre).\n• Esporta i tragitti (PDF): scegli il periodo (ultimo mese, 3 mesi, anno, tutto, oppure da un mese a un altro); il PDF contiene orari, durata, km e velocità massima STIMATA, il riepilogo mensile e l\'avvertenza che sono stime GPS senza valore di prova. Nessuna posizione.\n• Cancella tutti i tragitti: due domande. Prima «Cancellare lo storico?» (con «Esporta prima» per salvarne una copia); poi «Eliminare anche il riepilogo mensile?»: con «Mantieni» i tragitti cancellati restano nei totali dei mesi.'],
    ['Esperienza', 'Ciò che Φάρος impara su di te e sul tuo telefono:\n• Cosa ha imparato: accanto c\'è lo stato (Maturo o In apprendimento). Vedi la voce qui sotto.\n• Camminate: vedi la voce qui sotto.'],
    ['Cosa ha imparato', 'Φάρος impara come si muove il TUO telefono in auto, con il GPS come maestro, e impara anche dai falsi allarmi e dai cammini.\n\nIl modello è MATURO quando almeno 2 famiglie decidono e il telefono è stato quasi sempre (almeno l\'80% del tempo) in situazioni che il modello conosce; altrimenti è «in apprendimento», e la pagina dice perché.\n\nIn cima c\'è un riquadro con lo stato e il perché. Sotto, le 5 misure, una per riga, con il loro stato: Decide (distingue bene l\'auto); Sta imparando (servono dati o un altro tragitto); Non serve qui (dati sufficienti, ma su questo telefono quella grandezza non distingue: decidono le altre; si ricontrolla a ogni tragitto). La ⓘ di ogni riga spiega cosa misura e la formula. Le misure che non servono qui stanno in «Dettagli tecnici», con i numeri.\n\nDalla 3.8.3 ogni misura si verifica con un criterio nuovo e più severo, che conta i tragitti davvero indipendenti e quanto variano. Lo stato delle righe è quello del criterio nuovo; finché non ha dati sufficienti, Φάρος usa il criterio di prima, e la riga «Oggi la usa Φάρος» lo dice.\n\nLe misure: R e A (rotazione), LAT (spinta laterale in curva), T (rotazione lenta) e V (stabilità della vibrazione), queste due su una storia di 60 secondi.\n\nSenza GPS il telefono sa dire con certezza solo «fermo»: se il segnale si perde in viaggio, il blocco resta finché non cammini o finché passano 15 minuti senza prove di veicolo.'],
    ['Camminate', 'Φάρος non è un contapassi: riconosce le camminate, perché la prima camminata dopo la guida chiude il tragitto. In cima: se Φάρος riconosce già il tuo modo di camminare (sì, oppure «sta imparando») e quante camminate ha riconosciuto oggi, con il tempo a piedi. Una camminata si conta appena riconosciuta. Pochi passi disordinati in casa non sono una camminata e non compaiono.\n\nIn «Dettagli tecnici» restano i numeri per chi vuole verificare: il passo misurato, la stima dei passi (sul tapis roulant del 12/11 l\'errore è stato sotto il 2%, telefono in tasca), la «voce dell\'auto» (vibrazioni dell\'auto che somigliano a un passo) e il sobbalzo più forte della tua auto. Quando il ritmo non è chiaro Φάρος dice «non so» e non conta quei secondi.'],
    ['Da leggere', '• Manuale d\'uso: questa pagina; tocca un titolo per aprire la sezione.\n• La filosofia di Φάρος.\n• Note legali, con il numero di versione. Al primo avvio, e ogni volta che il testo cambia (anche dopo un aggiornamento), le si accetta facendole scorrere fino in fondo: prima di allora Φάρος resta ferma e una notifica lo ricorda.\n• Rivedi l\'introduzione: le pagine del primo avvio, gesto compreso.'],
    ['Il progetto Φάρος', '• Condividi Φάρος: un QR code da far inquadrare e il tasto «Invia il link». Il QR porta alla pagina di Google Play, senza codici di tracciamento.\n• Valuta su Google Play.\n• Codice sorgente e licenza: Φάρος è software libero; il tasto apre il codice.\n• Invia rapporto: un pacchetto .zip (diario, riassunto, apprendimento, casi dubbi) che mandi tu, con l\'app di posta che scegli. Nessuna posizione: contiene orari e km dei tragitti. Φάρος non te lo propone mai.\n• Φάρος per aziende e organizzazioni: stiamo valutando una versione per flotte, autoscuole e altre realtà; «Faccelo sapere» apre l\'app di posta per dirci se ti interessa; se non ce n\'è una, mostra l\'indirizzo da copiare.'],
    ['Sostieni Φάρος', 'Φάρος è gratuita e senza pubblicità. Se ti è utile puoi offrire un caffè su Ko-fi: nessun obbligo e niente in cambio.'],
    ['Cosa resta libero', 'Il criterio è semplice: resta libero ciò che serve alla guida o si usa ascoltando.\n\n• Navigatori: Google Maps, Waze e gli altri, Android Auto compreso.\n• Musica, radio, podcast, audiolibri e lettura ad alta voce: le app che si comandano dal volante, e i motori vocali del telefono, li riconosce Φάρος da sola.\n• Chiamate telefoniche, SMS con le app Messaggi del telefono (Google e Samsung) e app di emergenza (per esempio 112 Where ARE U).\n• Servizi per la strada: pedaggi, parcheggi, carburante e ricarica elettrica.\n• Pagamenti avvicinando il telefono (Google Wallet, Samsung Wallet, app delle banche).\n• Assistente Google, orologio e sveglie, servizi di sistema, accessibilità attivata da te, apparecchi acustici, Zello.\n• Controllo parentale: Google Family Link, Microsoft Family Safety, Norton Family.\n• La rete locale verso l\'auto.\n\nSocial, video, browser e app di chat restano bloccati, comprese le chiamate via internet (WhatsApp, Telegram, ecc.). Un\'app lasciata libera può mandare anche le sue notifiche.'],
    ['Permessi e batteria', 'Servono: posizione «Consenti sempre», notifiche, batteria «Senza restrizioni» e il consenso VPN. Il permesso «Attività fisica» è facoltativo: i passi rilevati da Android diventano un testimone in più per l\'apprendimento.\n\nAlcuni telefoni non lasciano ripartire le app dopo l\'accensione o le fermano in background: Φάρος lo misura e ti mostra dove sistemarlo.\n\nConsumo: in attesa Φάρος usa solo i sensori di movimento, che consumano pochissimo, e accende il GPS solo quando sembra che tu stia guidando. Durante la guida il GPS resta acceso e il consumo sale, come con un navigatore. Quanto consuma Φάρος sul tuo telefono lo trovi nelle impostazioni di Android, alla voce Batteria. Non serve terminarla dopo ogni viaggio.'],
    ['I tuoi dati', 'Per ogni viaggio: solo orario, durata, km, media e velocità massima. Sono STIME. Nessun percorso, nessuna posizione salvata. Le reti Wi-Fi sono annotate solo in forma anonima. Tutto resta sul telefono; il diario tecnico esce solo se lo mandi tu con «Invia rapporto».'],
    ['Limiti onesti', 'Φάρος agisce sui dati, non sul telefono: schermo, app senza internet e chiamate restano usabili. Da passeggero, in treno o in autobus il blocco può scattare: usa la barra «Riattiva dati» o il gesto (15 minuti); per tutto il viaggio, «Termina» nella notifica. Nessun sistema è infallibile: nel dubbio Φάρος tiene il blocco acceso.'],
  ];

  static const _sectionsEn = [
    ['What Φάρος is', 'Φάρος cuts internet data traffic while you drive, so notifications and social media do not reach you. Navigation, music and listening, calls, emergency apps and some road services stay free.\n\nΦάρος recognises driving using the phone\'s GPS and motion sensors. Every phone is different: sensors, GPS and power saving can delay or prevent recognition. That is why Φάρος is an aid, not a guarantee.\n\nIt is not a safety device: it helps your attention, it does not replace it. Responsibility for driving always remains yours.'],
    ['How it knows you are driving', 'Φάρος is always listening, even with the app closed, through the phone\'s motion sensors. When the motion looks like a vehicle it switches the GPS on for a few seconds and checks.\n\nThe block starts only when you exceed your speed threshold (10 km/h by default) and the GPS confirms a real movement, larger than the uncertainty of the positions. If you are walking at that moment, the check ends as a «false alarm» and Φάρος uses it to learn.\n\nOne GPS measurement is not enough: in the first seconds Φάρος repeats it with its own readings. If it does not repeat (it happens indoors, when the GPS «jumps»), the start is closed as «not confirmed», silently: it is not a trip and it is not saved. If you had really left, the check restarts by itself as soon as the car moves.\n\nOpening the app does not start the block: it only checks that automatic listening is alive.'],
    ['How it knows you have arrived', 'The end of the trip is the first stretch on foot. When you get out and walk, Φάρος recognises your step (in hand, pocket or bag) and gives your data back: after 8 or 16 seconds if the step is very clear, at the latest after about 24 seconds. It decides earlier only if the bounce is stronger than the strongest ever given by your car, which Φάρος learns by itself in about one hour of driving; until then it always waits the 24 seconds.\n\nTo avoid mistaking the car for a step, three laws apply: with good GPS a pedestrian speed is needed; with GPS lost while moving, the last speed seen must already have been a pedestrian\'s; when stopped, in a queue, the step and its harmonic must both appear with the strength of a walking body. Once your step has been learned, a «step» that looks more like the car than like you does not end the trip.\n\nRed lights and queues do NOT end the trip. If walking never comes (you stay in the car or leave the phone on board) the trip ends after 15 minutes stopped, counted from when the GPS saw you still. There is one count only: it goes on even if the GPS is lost and comes back; only a real restart resets it. Without GPS, picking the phone up does not count as a restart: it takes vehicle movement lasting at least the time to cover 100 metres at 10 km/h (36 seconds). In any case a stop with no evidence of movement ends at the latest after 45 minutes, even if the GPS comes and goes.\n\nOnly a few steps from the car to the door? If the phone connects to a Wi-Fi network where at least 2 of your trips have already ended (Φάρος learns them by itself) with the car stopped, the trip ends as soon as one of two things happens: you walk a few steps, or the GPS is lost completely because you have gone indoors. Wi-Fi alone with the car stopped in the open is not enough (it could be a red light near home), even with the phone in your hand. Without Wi-Fi, or with Wi-Fi off, nothing changes.'],
    ['At home, no GPS', 'Connected for at least 40 seconds to one of these arrival networks, Φάρος does not switch the GPS on to check movements: within the range of your home Wi-Fi you are not driving. As soon as the network is lost, listening goes back to normal. Networks that travel with you (the car hotspot, Android Auto) never count.'],
    ['By bicycle', 'By bike the block stays on as in a car. Pedalling, however, does not end the trip and teaches nothing to the car model.'],
    ['Main screen', 'From top to bottom, always in the same order:\n• Greeting and a sentence.\n• Notices: if something needs fixing, ONE box appears, the most important one, with its button. Once that is solved, the next one appears (see «Notices»).\n• Speed: always visible. With the screen open the GPS turns on only to show it (also on a train or as a passenger) and turns off as soon as you leave; it decides nothing. «—» = GPS off or permission denied; «N/A» = speed too uncertain or reading too old (it is not zero: it is unknown).\n• Status box: «Automatic mode active» (grey, when still), «Φάρος active» (light blue, while driving: data blocked, duration, km), «Slowing down», «Have you arrived?», «Paused until HH:MM» (yellow, after the red bar or the gesture). The ⓘ explains the status and tells how the GPS is.\n• One single button, which changes with the situation: «Start Φάρος now» (turns the block on by hand at once), «Resume now» (after the red bar or the gesture, turns listening back on before the time is up), «End drive» (press it when you have arrived: data comes back at once and listening restarts).\n• Red bar at the bottom, during the block: drag the knob to the right to get data back at once. The block stops for 15 minutes, then automatic listening restarts by itself, as after the emergency gesture.\n• «Your trips»: opens the trips page. It is not there while driving.\n• At the top: Share (QR code and «Send the link»; locked while driving) and the Settings gear.\n• «Stop» in the Φάρος notification: opens the app and asks for confirmation. If you confirm, it stops everything, block included, and closes the app. Automatic listening restarts only when you tap the Φάρος icon again (or restart the phone). You do not need it to save battery: see «Permissions and battery».\n• Pull the page down to refresh it.'],
    ['Your trips', 'Choose the period (last month, 3 months, year, all, or from one month to another): at the top the totals (trips, km, hours driving), below the trips day by day with time, duration, km and estimated maximum speed. It is read-only: export and delete are in Settings, group «Trips».\n\nThe phone keeps the details of the last 500 trips. Older ones, and those deleted choosing «Keep», remain only in the totals of each month, shown separately under «Summarised months».'],
    ['Notices', 'Notices appear at the top of the main screen, ONE at a time: the most important one. The title says the fact, the sentence the consequence, the button takes you where it is fixed. First what stops Φάρος from starting (red): it stays until fixed. Then what may slow it down (orange): close it with «Got it», and that problem does not come back for 7 days if unchanged. Once a notice is solved or closed, the next one appears. The optional (for example the Physical activity permission) is only in Settings. What Android does not let us check does not appear: it is not a fault. The item disappears by itself when the problem is solved.\n\n• Notifications arrive only for what stops Φάρος from starting, at most one a day. Single exception, at once: the data block not turning on while driving.\n• The phone battery saver is serious only if it turns GPS off with the screen off: Φάρος reads it from the phone.\n• «No network active» (grey) appears only without mobile data AND without Wi-Fi: it is information, not an alarm.\n• «The phone does not let Φάρος restart»: Φάρος MEASURED that after switch-on Android did not restart it (the first sign of life counts, not the request alone). The button opens the right page; if Φάρος\'s battery is restricted it offers that first. After opening it a «Being checked» line stays until the next switch-on.\n• Orange «Listening interrupted» box: it says WHEN in words (last night, today, yesterday…), for how long and the cause if known (including «Android restarted by itself», for example the nightly automatic restart). It disappears by itself as soon as Φάρος follows a trip. The «Remove restrictions» button appears only if Φάρος\'s battery really is restricted.\n• If you remove Φάρος\'s notification from the shade, Φάρος puts it back: it tells you it is listening.\n• Reminders: now and then, at the end of a trip, a silent notification asks you to rate the app or support the project. Never while driving, never with «Do not disturb», at most one a day; only a few times in all. Tap it to open the page, swipe it away for «Not now». It can be turned off in Android settings («Reminders» channel).\n• Purple «Files of different versions»: only if the app was built with wrong files.\n• Another VPN takes the place of Φάρος\'s VPN while you drive: a notification tells you at once. Tap it and confirm: Android turns the other VPN off and Φάρος turns the block back on by itself.\n• After the phone was switched off, the «Listening interrupted» box says Φάρος\'s last sign of life, when the phone was switched back on and whether Φάρος restarted by itself. If more than 15 minutes passed between the two it does not say «it was switched off»: it says Φάρος was not running in between, because the phone was off or Android had stopped it. Just tap «Got it».\n• On phones that do not restart Φάρος after switch-on (measured on 3 switch-ons in a row) the notice says so clearly: open Φάρος after every switch-on.'],
    ['The emergency gesture', 'The emergency gesture suspends the block for 15 minutes. It is meant for emergencies. The log records every use.\n\nHow: with the block on, grip the phone and shake it hard back and forth, twisting your wrist, for 2–3 seconds. A vibration confirms. After 15 minutes automatic listening restarts by itself. The red bar in the app does the same.\n\nNow and then, when you open the app and never while driving, Φάρος asks whether the gesture is clear and tells you when you last used it: after 30 days, then 60, then 120. Using the gesture or the red bar resets the count to 30.\n\nOn Motorola phones the same movement may switch on the torch: this is normal.'],
    ['Settings', 'One single page, with 8 groups: Block, Alerts and voice, Trips, Experience, Look and language, To read, The Φάρος project, Support Φάρος. Tap a title to open it: one opens at a time, and it moves to the middle of the screen. Inside, each row has a short title; the explanation is behind the ⓘ.\n\nWhile driving (above your speed threshold, with «Lock while driving» on) you can only read: anything that changes a setting or opens another app is locked. Opening and closing the groups and reading the ⓘ is always possible.'],
    ['Look and language', '• Your name: how Φάρος greets you. ✓ to save.\n• Language: Italian or English; applies to app, voice and notifications.\n• Dark mode: on or off.'],
    ['Block', '• Threshold (km/h): 10, 20 or 30. Above this speed the block starts.\n• End drive after: 3, 5 or 10 minutes stopped before «End drive» appears.\n• Lock while driving: above the threshold settings cannot be changed.\n• AI assistants: keeps Gemini, ChatGPT, Claude, Copilot and NotebookLM connected, for voice use and listening only. Applies from the next trip.\n• Auto-start: says whether listening is alive; «Test» checks sensors, permissions, battery and service, and says what to fix. If Android can «hibernate» Φάρος a row appears that takes you where to turn it off.\n• After a phone restart Φάρος must restart by itself. It is checked by opening the app at least 20 minutes after switch-on: before that there is not enough time to judge. If it fails to restart 3 switch-ons in a row, even after the proposed fix, the notice says that on that phone you must start it by hand, opening Φάρος after every switch-on.\n• 360° check: if something Φάρος needs is missing (location, GPS, VPN consent, automatic listening, notifications, battery, battery saver) a notice appears on the main screen, with the button that takes you where it is fixed. What Android does not let us check does not appear: it is not a fault.'],
    ['Alerts and voice', '• Mode: Voice, Sounds or None. The sounds are piano glissandos: going down = data blocked, going up = data restored.\n• The knob: with the voice it sets the speed, with sounds the volume; on release you hear a test.\n• Choose the alerts: a page with a switch for each of the 7 messages. While driving «data blocked», «data restored», «arrival»; while waiting battery almost empty, phone hot, battery at minimum, phone too hot. With sounds, at the bottom, «Test: block» and «Test: unblock».\n\nTurning a message off removes only the voice or the sound, not what Φάρος does. In «Sounds» the messages without their own sound stay silent (the notification remains). Φάρος is silent during a phone call (normal or WhatsApp) and with the phone\'s «Do not disturb» on.'],
    ['Trips', '• Your trips: the same page as on the main screen (it does not open while driving).\n• Export trips (PDF): choose the period (last month, 3 months, year, all, or from one month to another); the PDF contains times, duration, km and ESTIMATED maximum speed, the monthly summary and the warning that these are GPS estimates with no evidential value. No location.\n• Delete all trips: two questions. First «Delete the history?» (with «Export first» to save a copy); then «Delete the monthly summary too?»: with «Keep» the deleted trips stay in the monthly totals.'],
    ['Experience', 'What Φάρος learns about you and your phone:\n• What it has learned: next to it there is the status (Mature or Learning). See below.\n• Walks: see below.'],
    ['What it has learned', 'Φάρος learns how YOUR phone moves in the car, with the GPS as teacher, and it also learns from false alarms and walks.\n\nThe model is MATURE when at least 2 families decide and the phone has almost always (at least 80% of the time) been in situations the model knows; otherwise it is «learning», and the page says why.\n\nAt the top there is a box with the status and the reason. Below, the 5 measures, one per row, with their status: Decides (tells the car apart well); Learning (more data or another trip needed); Not needed here (enough data, but on this phone that quantity does not tell them apart: the others decide; re-checked on every trip). The ⓘ of each row explains what it measures and the formula. The measures not needed here are in «Technical details», with the numbers.\n\nSince 3.8.3 every measure is checked with a new, stricter criterion that counts the truly independent trips and how much they vary. The status of the rows is the new criterion\'s; until it has enough data, Φάρος uses the previous criterion, and the line «Used by Φάρος today» says so.\n\nThe measures: R and A (rotation), LAT (sideways push in bends), T (slow rotation) and V (vibration steadiness), these two over a 60-second history.\n\nWithout GPS the phone can only say «still» with certainty: if the signal is lost during a trip, the block stays on until you walk or until 15 minutes pass without evidence of a vehicle.'],
    ['Walks', 'Φάρος is not a step counter: it recognises walks, because the first walk after driving ends the trip. At the top: whether Φάρος already recognises the way you walk (yes, or «learning») and how many walks it has recognised today, with the time on foot. A walk is counted as soon as it is recognised. A few scattered steps at home are not a walk and do not appear.\n\n«Technical details» keeps the numbers for those who want to check: the measured step, the step estimate (on the treadmill on 12/11 the error was below 2%, phone in pocket), the «car\'s voice» (car vibrations that look like a step) and the strongest bounce of your car. When the rhythm is not clear Φάρος says «don\'t know» and does not count those seconds.'],
    ['To read', '• User manual: this page; tap a title to open the section.\n• The philosophy of Φάρος.\n• Legal notes, with the version number. At first start, and every time the text changes (also after an update), you accept them after scrolling to the end: until then Φάρος stays stopped and a notification reminds you.\n• View the introduction again: the first-start pages, gesture included.'],
    ['The Φάρος project', '• Share Φάρος: a QR code to scan and the «Send the link» button. The QR leads to the Google Play page, with no tracking codes.\n• Rate on Google Play.\n• Source code and license: Φάρος is free software; the button opens the code.\n• Send report: a .zip package (log, summary, learning, doubtful cases) that you send, with the mail app you choose. No location: it contains trip times and km. Φάρος never suggests it to you.\n• Φάρος for companies and organisations: we are considering a version for fleets, driving schools and other organisations; «Let us know» opens the mail app to tell us if you are interested; if there is none, it shows the address to copy.'],
    ['Support Φάρος', 'Φάρος is free and without advertising. If you find it useful you can buy a coffee on Ko-fi: no obligation and nothing in return.'],
    ['What stays free', 'The rule is simple: what serves the driving or is used by listening stays free.\n\n• Navigation: Google Maps, Waze and others, Android Auto included.\n• Music, radio, podcasts, audiobooks and reading aloud: apps you control from the steering wheel, and the phone\'s voice engines, are recognised by Φάρος by itself.\n• Phone calls, texts with the phone\'s Messages apps (Google and Samsung) and emergency apps (for example 112 Where ARE U).\n• Road services: tolls, parking, fuel and electric charging.\n• Paying by holding the phone near the reader (Google Wallet, Samsung Wallet, banking apps).\n• Google Assistant, clock and alarms, system services, accessibility you turned on, hearing aids, Zello.\n• Parental control: Google Family Link, Microsoft Family Safety, Norton Family.\n• The local network to the car.\n\nSocial media, video, browsers and chat apps stay blocked, including internet calls (WhatsApp, Telegram, etc.). An app left free can also send its notifications.'],
    ['Permissions and battery', 'Required: location «Allow all the time», notifications, battery «Unrestricted» and VPN consent. The «Physical activity» permission is optional: the steps detected by Android become one more witness for learning.\n\nSome phones do not let apps restart after switch-on or stop them in the background: Φάρος measures it and shows you where to fix it.\n\nBattery use: while waiting, Φάρος only uses the motion sensors, which use very little, and turns on GPS only when it looks like you are driving. While driving GPS stays on and use goes up, as with a navigator. How much Φάρος uses on your phone is shown in the Android settings, under Battery. You do not need to stop it after every trip.'],
    ['Your data', 'For each trip: only time, duration, km, average and maximum speed. These are ESTIMATES. No route, no position saved. Wi-Fi networks are noted only in anonymous form. Everything stays on your phone; the technical log leaves it only if you send it with «Send report».'],
    ['Honest limits', 'Φάρος acts on data, not on the phone: the screen, offline apps and calls remain usable. As a passenger, on a train or a bus the block may start: use the «Restore data» bar or the gesture (15 minutes); for the whole journey, «Stop» in the notification. No system is infallible: when in doubt, Φάρος keeps the block on.'],
  ];
}

class _ManualState extends State<ManualScreen> {
  int? _aperta;
  final Map<int, GlobalKey> _chiavi = {};

  void _apri(int i) {
    setState(() => _aperta = _aperta == i ? null : i);
    if (_aperta == null) return;
    Future.delayed(const Duration(milliseconds: 260), () {
      if (!mounted || _aperta != i) return;
      final ctx = _chiavi[i]?.currentContext;
      if (ctx != null) Scrollable.ensureVisible(ctx, alignment: 0.0, duration: const Duration(milliseconds: 250), curve: Curves.easeOut);
    });
  }

  @override
  Widget build(BuildContext context) {
    final it = AppSettings.language == 'it';
    final sections = it ? ManualScreen._sectionsIt : ManualScreen._sectionsEn;
    final dark = Theme.of(context).brightness == Brightness.dark;
    return Scaffold(
      appBar: AppBar(title: Text(L.t('set_manual')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: SingleChildScrollView(padding: const EdgeInsets.fromLTRB(14, 14, 14, 48), child: Column(children: [
        for (var i = 0; i < sections.length; i++) Card(
          key: _chiavi.putIfAbsent(i, () => GlobalKey()),
          margin: const EdgeInsets.symmetric(vertical: 4),
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14),
              side: BorderSide(color: Colors.grey.withOpacity(0.35), width: 1)),
          clipBehavior: Clip.antiAlias,
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            InkWell(onTap: () => _apri(i), child: Padding(padding: const EdgeInsets.fromLTRB(16, 14, 12, 14), child: Row(children: [
              Expanded(child: Text(sections[i][0], style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600,
                  color: dark ? kEmeraldLt : kEmerald))),
              AnimatedRotation(turns: _aperta == i ? 0.5 : 0.0, duration: const Duration(milliseconds: 200),
                  child: const Icon(Icons.expand_more)),
            ]))),
            AnimatedSize(duration: const Duration(milliseconds: 220), curve: Curves.easeOut, alignment: Alignment.topCenter,
              child: _aperta == i
                  ? Padding(padding: const EdgeInsets.fromLTRB(16, 0, 16, 16), child: Text(sections[i][1],
                      style: TextStyle(fontSize: 15, height: 1.55, color: dark ? Colors.white.withOpacity(0.87) : Colors.black87)))
                  : const SizedBox(width: double.infinity)),
          ])),
      ]))),
    );
  }
}

class ProvaPassoScreen extends StatefulWidget {
  const ProvaPassoScreen({super.key});
  @override State<ProvaPassoScreen> createState() => _ProvaPassoState();
}
class _ProvaPassoState extends State<ProvaPassoScreen> {
  final _vel = TextEditingController(text: '3.5');
  final _passi = TextEditingController();
  String _fase = 'ferma';
  int _resta = 0;
  bool _daContare = false;
  bool _salvato = false;
  Timer? _t;

  bool get _it => AppSettings.language == 'it';
  double get _kmh => double.tryParse(_vel.text.replaceAll(',', '.')) ?? double.nan;

  @override
  void initState() { super.initState(); _aggiorna(); _t = Timer.periodic(const Duration(milliseconds: 500), (_) => _aggiorna()); }
  @override
  void dispose() { _t?.cancel(); _vel.dispose(); _passi.dispose(); super.dispose(); }

  Future<void> _aggiorna() async {
    final m = await DriveChannel.provaPassoStato();
    if (!mounted || m == null) return;
    final f = (m['fase'] ?? 'ferma').toString();
    setState(() {
      if (_fase != 'ferma' && f == 'ferma') { _daContare = true; _salvato = false; }
      _fase = f;
      _resta = (m['restaS'] is int) ? m['restaS'] as int : 0;
    });
  }

  Future<void> _avvia() async {
    FocusScope.of(context).unfocus();
    final ok = await DriveChannel.provaPassoAvvia(120, _kmh);
    if (!mounted) return;
    if (!ok) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(_it ? 'Prova non avviata' : 'Test not started')));
    setState(() { _daContare = false; _salvato = false; _passi.clear(); });
    _aggiorna();
  }

  Future<void> _salva() async {
    final n = int.tryParse(_passi.text.trim());
    if (n == null || n < 0) return;
    FocusScope.of(context).unfocus();
    final ok = await DriveChannel.provaPassoConteggio(n, _kmh);
    if (!mounted) return;
    setState(() => _salvato = ok);
  }

  @override
  Widget build(BuildContext context) {
    final inCorso = _fase != 'ferma';
    final stato = _fase == 'attesa'
        ? (_it ? 'Metti il telefono in tasca: la registrazione parte fra $_resta s (una vibrazione).'
               : 'Put the phone in your pocket: recording starts in $_resta s (one vibration).')
        : _fase == 'registra'
            ? (_it ? 'Registrazione in corso: mancano $_resta s. Alla fine due vibrazioni.'
                   : 'Recording: $_resta s left. Two vibrations at the end.')
            : (_it ? 'Pronta.' : 'Ready.');
    return Scaffold(
      appBar: AppBar(title: Text(_it ? 'Prova passo' : 'Step test')),

      body: ListView(padding: EdgeInsets.fromLTRB(16, 16, 16, 16 + MediaQuery.of(context).viewPadding.bottom), children: [
        Text(_it
            ? 'Strumento di misura provvisorio. Registra per 2 minuti tutti i sensori di movimento mentre cammini '
              '(anche a schermo spento). Conta i passi a mano, destro e sinistro insieme, e scrivili alla fine. '
              'Il file entra nel pacchetto del diario.'
            : 'Temporary measurement tool. Records all motion sensors for 2 minutes while you walk (screen off too). '
              'Count your steps by hand, left and right together, and enter them at the end. The file goes into the log bundle.',
            style: const TextStyle(fontSize: 13)),
        const SizedBox(height: 16),
        TextField(controller: _vel, enabled: !inCorso,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: _it ? 'Velocità del tapis roulant (km/h)' : 'Treadmill speed (km/h)')),
        const SizedBox(height: 16),
        Text(stato, style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600)),
        const SizedBox(height: 12),
        if (!inCorso) ElevatedButton(onPressed: _avvia, child: Text(_it ? 'Avvia la prova (2 minuti)' : 'Start the test (2 minutes)')),
        if (inCorso) OutlinedButton(onPressed: () => DriveChannel.provaPassoFerma(), child: Text(_it ? 'Interrompi' : 'Stop')),
        if (_daContare && !inCorso) ...[
          const SizedBox(height: 24),
          TextField(controller: _passi, keyboardType: TextInputType.number,
              decoration: InputDecoration(labelText: _it ? 'Passi contati a mano' : 'Steps counted by hand')),
          const SizedBox(height: 8),
          ElevatedButton(onPressed: _salvato ? null : _salva, child: Text(_salvato
              ? (_it ? 'Salvato: ora esporta il diario' : 'Saved: now export the log')
              : (_it ? 'Salva il conteggio' : 'Save the count'))),
        ],
      ]),
    );
  }
}

class AvvisiScreen extends StatefulWidget {
  const AvvisiScreen({super.key});
  @override State<AvvisiScreen> createState() => _AvvisiState();
}

class _AvvisiState extends State<AvvisiScreen> {

  bool _bloccoVisto = false;
  bool get _locked => impostazioniBloccate();
  void _suStato() { final b = _locked; if (b != _bloccoVisto && mounted) setState(() => _bloccoVisto = b); }
  @override void initState() { super.initState(); _bloccoVisto = _locked; appState.addListener(_suStato); }
  @override void dispose() { appState.removeListener(_suStato); super.dispose(); }

  static const List<List<Object>> _guida = [
    ['vpn_on',  'avv_m_vpn_on',  'avv_m_vpn_on_s',  true],
    ['vpn_off', 'avv_m_vpn_off', 'avv_m_vpn_off_s', true],
    ['ready',   'avv_m_ready',   'avv_m_ready_s',   false],
  ];
  static const List<List<Object>> _attesa = [
    ['batt_rallenta',  'avv_m_batt_r',  'avv_m_batt_r_s',  false],
    ['caldo_rallenta', 'avv_m_caldo_r', 'avv_m_caldo_r_s', false],
    ['batt_ferma',     'avv_m_batt_f',  'avv_m_batt_f_s',  false],
    ['caldo_ferma',    'avv_m_caldo_f', 'avv_m_caldo_f_s', false],
  ];

  Widget _interruttore(List<Object> m) {
    final chiave = m[0] as String;
    final conSuono = m[3] as bool;
    final modo = AppSettings.avvisi;

    final efficace = modo == 'voce' || (modo == 'suoni' && conSuono);

    final perche = !efficace ? (modo == 'nessuno' ? L.t('avv_m_spenti') : L.t('avv_m_nosuono')) : null;
    return Riga(
      titolo: L.t(m[1] as String),
      info: L.t(m[2] as String),
      abilitata: efficace && !_locked,
      destra: Switch.adaptive(
        value: AppSettings.voceAttiva(chiave),
        activeColor: kEmerald,
        onChanged: (efficace && !_locked) ? (v) async { await AppSettings.setVoceAttiva(chiave, v); if (mounted) setState(() {}); } : null),
      sotto: perche == null ? null : Text(perche, style: const TextStyle(fontSize: 13, color: Colors.grey)),
    );
  }

  Widget _gruppo(String titolo, List<List<Object>> lista) => Card(
    margin: const EdgeInsets.symmetric(vertical: 6),
    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14),
        side: BorderSide(color: Colors.grey.withOpacity(0.35), width: 1)),
    clipBehavior: Clip.antiAlias,
    child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Padding(padding: const EdgeInsets.fromLTRB(16, 14, 16, 4),
        child: Text(titolo, style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700))),
      ...righeConLinee([for (final m in lista) _interruttore(m)]),
    ]));

  @override
  Widget build(BuildContext context) {
    return Scaffold(

      appBar: AppBar(title: Text(L.t('g_quali')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0,
        actions: [IconButton(icon: const Icon(Icons.info_outline), tooltip: L.t('g_nota_avvisi'),
          onPressed: () => mostraInfo(context, L.t('g_quali'), '${L.t('set_avvisi_sub')}\n\n${L.t('avv_nota')}'))]),
      body: SafeArea(child: ListView(padding: const EdgeInsets.fromLTRB(12, 12, 12, 40), children: [
        _gruppo(L.t('avv_g_guida'), _guida),
        _gruppo(L.t('avv_g_attesa'), _attesa),

        if (AppSettings.avvisi == 'suoni') Padding(padding: const EdgeInsets.only(top: 12), child: Row(children: [
          Expanded(child: OutlinedButton.icon(onPressed: _locked ? null : () => DriveChannel.testSuono(AppSettings.suoniVol, true),

            icon: const Icon(Icons.arrow_downward, size: 18), label: Text(L.t('avv_prova_su')))),
          const SizedBox(width: 10),
          Expanded(child: OutlinedButton.icon(onPressed: _locked ? null : () => DriveChannel.testSuono(AppSettings.suoniVol, false),
            icon: const Icon(Icons.arrow_upward, size: 18), label: Text(L.t('avv_prova_giu')))),
        ])),
      ])),
    );
  }
}

class CamminoScreen extends StatefulWidget {
  const CamminoScreen({super.key});
  @override State<CamminoScreen> createState() => _CamminoState();
}
class _CamminoState extends State<CamminoScreen> with WidgetsBindingObserver {
  Map? _m;
  bool _caricato = false;

  @override
  void initState() { super.initState(); WidgetsBinding.instance.addObserver(this); _carica(); }
  @override
  void dispose() { WidgetsBinding.instance.removeObserver(this); super.dispose(); }
  @override
  void didChangeAppLifecycleState(AppLifecycleState s) { if (s == AppLifecycleState.resumed) _carica(); }

  Future<void> _carica() async {
    final m = await DriveChannel.cammino();
    if (mounted) setState(() { _m = m; _caricato = true; });
  }

  static double _d(dynamic x) => (x is num) ? x.toDouble() : double.nan;
  static String _n(double x, {int dec = 0}) => x.isFinite ? x.toStringAsFixed(dec) : '—';

  static String _aPiedi(double s, bool it) {
    if (!s.isFinite || s <= 0) return it ? 'meno di un minuto' : 'under a minute';
    if (s < 60) return '${s.round()} s';
    return _durata(s, it);
  }

  static String _durata(double s, bool it) {
    if (!s.isFinite || s <= 0) return it ? 'nessuna' : 'none';
    final m = (s / 60).round();
    if (m < 60) return '$m min';
    return '${m ~/ 60} h ${(m % 60).toString().padLeft(2, '0')} min';
  }

  Widget _scheda(String titolo, List<Widget> righe) => Card(child: Padding(
    padding: const EdgeInsets.all(14),
    child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Text(titolo, style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
      const SizedBox(height: 6),
      ...righe,
    ])));
  Widget _t(String s, {Color? c, bool b = false}) => Padding(padding: const EdgeInsets.only(top: 3),
    child: Text(s, style: TextStyle(fontSize: 12.5, height: 1.4, color: c, fontWeight: b ? FontWeight.w600 : FontWeight.normal)));

  @override
  Widget build(BuildContext context) {
    final it = AppSettings.language == 'it';
    final m = _m;
    return Scaffold(
      appBar: AppBar(title: Text(L.t('set_cammino')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: !_caricato
        ? const Center(child: CircularProgressIndicator())
        : (m == null || m.isEmpty)
          ? Padding(padding: const EdgeInsets.all(24), child: Text(it
              ? 'Ancora nessun dato: Φάρος comincia a riconoscere il passo quando l\'ascolto automatico è attivo.'
              : 'No data yet: Φάρος starts recognising your step when automatic listening is on.'))
          : RefreshIndicator(onRefresh: _carica, child: ListView(padding: const EdgeInsets.fromLTRB(16, 16, 16, 48), children: _contenuto(m, it))),
      ),
    );
  }

  List<Widget> _contenuto(Map m, bool it) {
    final minEs = (_d(m['minEsempi'])).isFinite ? _d(m['minEsempi']).toInt() : 10;
    final tuoN = _d(m['tuoN']).isFinite ? _d(m['tuoN']).toInt() : 0;
    final autoN = _d(m['autoN']).isFinite ? _d(m['autoN']).toInt() : 0;
    final sobN = _d(m['sobAutoN']).isFinite ? _d(m['sobAutoN']).toInt() : 0;
    final sobMinN = _d(m['sobAutoMinN']).isFinite ? _d(m['sobAutoMinN']).toInt() : 0;
    final sobMax = _d(m['sobAutoMax']);
    final tuoF = _d(m['tuoPassiS']);
    final tuoA = _d(m['tuoAmp']);
    final autoA = _d(m['autoAmp']);
    final passiOggi = _d(m['passiOggi']);
    final cammOggi = _d(m['camminateOggi']).isFinite ? _d(m['camminateOggi']).toInt() : 0;
    final cammOggiS = _d(m['camminateOggiS']);
    final ossOggi = _d(m['osservatoOggiS']);
    final secGiorno = _d(m['secondiGiorno']);
    final copertura = (ossOggi.isFinite && secGiorno > 0) ? (ossOggi / secGiorno * 100.0).clamp(0.0, 100.0).toDouble() : double.nan;
    final ieri = (m['ieriGiorno'] ?? '').toString();
    final passiIeri = _d(m['passiIeri']);

    final y = DateTime.now().subtract(const Duration(days: 1));
    final ieriVero = '${y.year}-${y.month.toString().padLeft(2, '0')}-${y.day.toString().padLeft(2, '0')}';
    final ieriData = ieri.length == 10 ? '${ieri.substring(8, 10)}/${ieri.substring(5, 7)}' : ieri;
    final titoloIeri = ieri == ieriVero
        ? (it ? 'Ieri ($ieriData)' : 'Yesterday ($ieriData)')
        : (it ? 'Ultimo giorno con dati ($ieriData)' : 'Last day with data ($ieriData)');

    final imparato = tuoN >= minEs;
    return [

      Container(
        width: double.infinity,
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: (imparato ? kEmerald : kGold).withOpacity(0.12),
          borderRadius: BorderRadius.circular(14),
          border: Border.all(color: (imparato ? kEmerald : kGold).withOpacity(0.6), width: 1.2)),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text(imparato
            ? (it ? 'Φάρος riconosce il tuo passo: sì' : 'Φάρος recognises your step: yes')
            : (it ? 'Φάρος sta imparando il tuo passo ($tuoN di $minEs camminate)' : 'Φάρος is learning your step ($tuoN of $minEs walks)'),
            style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700)),
        const SizedBox(height: 8),

        Text(cammOggi <= 0
            ? (it ? 'Oggi nessuna camminata riconosciuta finora' : 'No walk recognised so far today')
            : (it ? 'Camminate riconosciute oggi: $cammOggi · ${_aPiedi(cammOggiS, it)} a piedi'
                  : 'Walks recognised today: $cammOggi · ${_aPiedi(cammOggiS, it)} on foot'),
            style: const TextStyle(fontSize: 15, height: 1.4)),
        const SizedBox(height: 8),
        Text(it
            ? 'Quando scendi dall\'auto e cammini, Φάρος riconosce il passo e chiude il tragitto. Non devi fare nulla.'
            : 'When you get out of the car and walk, Φάρος recognises your step and ends the trip. You do not need to do anything.',
            style: const TextStyle(fontSize: 13.5, color: Colors.grey, height: 1.35)),
      ])),
      const SizedBox(height: 14),
      Card(
        margin: EdgeInsets.zero,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14),
            side: BorderSide(color: Colors.grey.withOpacity(0.35), width: 1)),
        clipBehavior: Clip.antiAlias,
        child: ExpansionTile(
        title: Text(it ? 'Dettagli tecnici' : 'Technical details', style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
        childrenPadding: const EdgeInsets.fromLTRB(4, 0, 4, 8),
        children: [
      _scheda(it ? 'Il tuo cammino' : 'Your walk', [
        _t(tuoN >= minEs
            ? (it ? 'Imparato da $tuoN cammini fuori dall\'auto.' : 'Learned from $tuoN walks outside the car.')
            : (it ? 'Sta imparando: $tuoN cammini fuori dall\'auto, ne servono $minEs.' : 'Learning: $tuoN walks outside the car, $minEs needed.'),
            c: tuoN >= minEs ? kEmerald : null, b: true),
        if (tuoF.isFinite) _t(it ? 'Ritmo: ${_n(tuoF, dec: 2)} passi al secondo [misurato]' : 'Rhythm: ${_n(tuoF, dec: 2)} steps per second [measured]'),
        if (tuoA.isFinite) _t(it ? 'Ampiezza tipica: ${_n(tuoA, dec: 2)} m/s² [misurato]' : 'Typical amplitude: ${_n(tuoA, dec: 2)} m/s² [measured]'),
        _t(it ? 'Un cammino diventa "tuo" se nei 3 minuti dopo non parte un tragitto.' : 'A walk becomes "yours" if no trip starts in the following 3 minutes.', c: Colors.grey),
      ]),
      _scheda(it ? 'La voce dell\'auto' : 'The car\'s voice', [
        _t(it ? 'Vibrazioni dell\'auto in marcia che somigliano a un passo: $autoN esempi (servono $minEs).'
              : 'Vibrations of the moving car that look like a step: $autoN examples ($minEs needed).', b: true),
        if (autoA.isFinite) _t(it ? 'Ampiezza tipica: ${_n(autoA, dec: 2)} m/s² [misurato]' : 'Typical amplitude: ${_n(autoA, dec: 2)} m/s² [measured]'),
        _t((tuoN >= minEs && autoN >= minEs)
            ? (it ? 'Attivo: un "passo" che somiglia più all\'auto che a te non chiude il tragitto.' : 'Active: a "step" that looks more like the car than like you does not end the trip.')
            : (it ? 'Non ancora attivo: servono $minEs esempi di entrambi. Intanto valgono le altre leggi (GPS, sequenza, corpo).'
                  : 'Not active yet: $minEs examples of both are needed. Meanwhile the other laws apply (GPS, sequence, body).'),
            c: Colors.grey),

        if (sobMinN > 0) _t(sobN >= sobMinN
            ? (it ? 'Decisione anticipata (8 o 16 s): attiva. Sobbalzo più forte della tua auto: ${_n(sobMax, dec: 2)} volte quello minimo di un corpo che cammina [misurato su $sobN finestre di guida]. Si decide prima solo sopra questo valore.'
                  : 'Early decision (8 or 16 s): active. Strongest bounce of your car: ${_n(sobMax, dec: 2)} times the minimum of a walking body [measured over $sobN driving windows]. It decides earlier only above this value.')
            : (it ? 'Decisione anticipata (8 o 16 s): non ancora attiva. Guida osservata: $sobN di $sobMinN finestre (circa ${(sobN * 7.9 / 60).round()} di ${(sobMinN * 7.9 / 60).round()} minuti). Intanto si aspettano sempre 24 s.'
                  : 'Early decision (8 or 16 s): not active yet. Driving observed: $sobN of $sobMinN windows (about ${(sobN * 7.9 / 60).round()} of ${(sobMinN * 7.9 / 60).round()} minutes). Meanwhile it always waits 24 s.'),
            c: Colors.grey),
      ]),
      _scheda(it ? 'Passi di oggi' : 'Today\'s steps', [
        _t(it ? 'Stima di Φάρος: ${_n(passiOggi)} passi' : 'Φάρος estimate: ${_n(passiOggi)} steps', b: true),
        _t(it ? 'Tempo osservato: ${_durata(ossOggi, it)}${copertura.isFinite ? ' (${_n(copertura)}% della giornata finora)' : ''}. Fuori da questo tempo i passi non si vedono.'
              : 'Time observed: ${_durata(ossOggi, it)}${copertura.isFinite ? ' (${_n(copertura)}% of the day so far)' : ''}. Steps outside this time are not seen.', c: Colors.grey),

        _t(it ? 'Incertezza: il passo si misura nel tempo sul ciclo di due passi (la falcata). Sul tapis roulant del 12/11 l\'errore è stato sotto il 2% a 2,5, 3,5 e 5 km/h [misurato, telefono in tasca]. Quando la falcata non è chiara Φάρος dice «non so» e quei secondi non si contano: la stima è per difetto. Non è ancora provata con il telefono in mano né su altre persone.'
              : 'Uncertainty: the step is measured in time on the two-step cycle (the stride). On the treadmill on 12/11 the error was below 2% at 2.5, 3.5 and 5 km/h [measured, phone in pocket]. When the stride is not clear Φάρος says "don\'t know" and those seconds are not counted: the estimate is a lower bound. Not yet tested with the phone in hand or on other people.', c: Colors.grey),

      ]),
      if (ieri.isNotEmpty) _scheda(titoloIeri, [
        _t(it ? 'Φάρος: ${_n(passiIeri)} passi in ${_durata(_d(m['osservatoIeriS']), it)} osservati'
              : 'Φάρος: ${_n(passiIeri)} steps in ${_durata(_d(m['osservatoIeriS']), it)} observed'),
      ]),
        ])),
    ];
  }
}

class CondividiScreen extends StatefulWidget {
  const CondividiScreen({super.key});
  @override State<CondividiScreen> createState() => _CondividiState();
}

class _CondividiState extends State<CondividiScreen> {
  bool _bloccoVisto = false;
  void _suStato() { final b = impostazioniBloccate(); if (b != _bloccoVisto && mounted) setState(() => _bloccoVisto = b); }
  @override void initState() { super.initState(); _bloccoVisto = impostazioniBloccate(); appState.addListener(_suStato); }
  @override void dispose() { appState.removeListener(_suStato); super.dispose(); }

  @override
  Widget build(BuildContext context) {
    final bloccato = impostazioniBloccate();

    return Scaffold(
      appBar: AppBar(title: Text(L.t('share_t')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0,
        actions: [IconButton(icon: const Icon(Icons.info_outline), tooltip: L.t('share_t'),
          onPressed: () => mostraInfo(context, L.t('share_t'), L.t('share_dopo')))]),
      body: SafeArea(child: SingleChildScrollView(padding: const EdgeInsets.fromLTRB(20, 24, 20, 40), child: Column(children: [

        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(color: Colors.white, borderRadius: BorderRadius.circular(16)),
          child: LayoutBuilder(builder: (ctx, c) {
            final lato = (c.maxWidth.isFinite ? c.maxWidth : 280.0).clamp(160.0, 320.0).toDouble();
            return QrImageView(
              data: kPlayUrl,
              version: QrVersions.auto,
              size: lato,
              backgroundColor: Colors.white,
              semanticsLabel: L.t('share_t'),
            );
          }),
        ),
        const SizedBox(height: 16),
        Text(L.t('share_qr_sub'), textAlign: TextAlign.center, style: const TextStyle(fontSize: 15, height: 1.4)),
        const SizedBox(height: 22),
        SizedBox(width: double.infinity, child: ElevatedButton.icon(
          style: ElevatedButton.styleFrom(backgroundColor: kVerdeTasto, foregroundColor: glifoSu(kVerdeTasto),
              elevation: 6, shadowColor: Colors.black,
              padding: const EdgeInsets.symmetric(vertical: 16), shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16))),
          onPressed: bloccato ? null : () => Share.share('${L.t('share_msg')} $kPlayUrl'),
          icon: const Icon(Icons.ios_share),
          label: Text(L.t('share_invia'), style: const TextStyle(fontSize: 17, fontWeight: FontWeight.bold)))),
        if (bloccato) Padding(padding: const EdgeInsets.only(top: 10),
          child: Text(L.t('set_locked_msg'), textAlign: TextAlign.center, style: const TextStyle(fontSize: 13, color: Colors.orange))),
      ]))),
    );
  }
}

class DisclaimerScreen extends StatelessWidget {
  const DisclaimerScreen({super.key});
  @override
  Widget build(BuildContext context) {
    final it = AppSettings.language == 'it';
    final dark = Theme.of(context).brightness == Brightness.dark;
    return Scaffold(
      appBar: AppBar(title: Text(L.t('set_disclaimer')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: SingleChildScrollView(padding: const EdgeInsets.fromLTRB(16, 16, 16, 48), child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text('Φάρος v$kVersion · by $kDeveloper', style: TextStyle(fontSize: 11, color: Colors.grey.shade500)),
        Text(it ? 'Disclaimer della versione $kVersion' : 'Disclaimer for version $kVersion', style: TextStyle(fontSize: 11, color: Colors.grey.shade500)),
        const SizedBox(height: 20),
        ...(it ? _itSections : _enSections).map((sec) => Padding(padding: const EdgeInsets.only(bottom: 20), child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(sec[0], style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold, color: dark ? kEmeraldLt : kEmerald)),
          const SizedBox(height: 6),
          Text(sec[1], style: TextStyle(fontSize: 14.5, color: dark ? Colors.white.withOpacity(0.87) : Colors.black87, height: 1.55)),
        ]))),
      ]))),
    );
  }

  static const _itSections = [
    ['Art. 1 — Finalità e natura dell\'Applicazione',
     'Pharos è un\'applicazione mobile gratuita e open source progettata come ausilio contro la distrazione alla guida: riconosce automaticamente, in modo approssimativo, le sessioni di guida tramite il segnale GPS e i sensori di movimento del dispositivo e, durante tali sessioni, limita su scelta volontaria dell\'utente il traffico dati di determinate applicazioni. Pharos NON è un dispositivo di sicurezza omologato, certificato o approvato ai sensi di alcuna normativa vigente, e NON sostituisce, integra o modifica in alcun modo le misure di sicurezza previste dal Codice della Strada o da qualsiasi altra normativa applicabile. L\'Applicazione costituisce un mero ausilio volontario e accessorio, privo di qualsiasi valenza certificativa o di garanzia di risultato.'],
    ['Art. 2 — Responsabilità esclusiva del conducente',
     'L\'utilizzo di Pharos non esonera il conducente da alcuna responsabilità civile, penale o amministrativa derivante dalla conduzione del veicolo. Il conducente è e rimane in ogni momento l\'UNICO ed ESCLUSIVO responsabile della propria condotta di guida, del rispetto del Codice della Strada (D.Lgs. 285/1992 e successive modificazioni) e di ogni normativa locale, nazionale o internazionale applicabile nel luogo di utilizzo. L\'obbligo di prudenza, attenzione e diligenza alla guida permane integralmente ed esclusivamente in capo al conducente, indipendentemente dall\'installazione, dall\'attivazione o dal funzionamento dell\'Applicazione.'],
    ['Art. 3 — Assenza di garanzie e fornitura «così com\'è»',
     'Nei limiti massimi consentiti dalla legge applicabile, l\'Applicazione è fornita «così com\'è» e «come disponibile» (as is / as available), senza garanzie di alcun tipo, esplicite o implicite, incluse, a titolo esemplificativo e non esaustivo, le garanzie di commerciabilità, idoneità a uno scopo specifico, continuità, accuratezza o assenza di errori. Lo Sviluppatore non garantisce che l\'Applicazione sia priva di difetti, che funzioni senza interruzioni, ritardi o malfunzionamenti, che si attivi o disattivi correttamente in ogni circostanza, né che sia compatibile con ogni dispositivo, sistema operativo, versione software o configurazione. L\'intero rischio derivante dall\'uso dell\'Applicazione ricade esclusivamente sull\'utente.'],
    ['Art. 4 — Esclusione di affidamento — l\'Applicazione può non attivarsi o fallire',
     'L\'utente riconosce e accetta espressamente che il funzionamento di Pharos dipende da fattori tecnici non controllabili dallo Sviluppatore, tra cui: la disponibilità e la precisione del segnale GPS, le politiche di gestione dei processi in background del sistema operativo, le impostazioni di risparmio energetico del dispositivo, la revoca di permessi da parte del sistema o dell\'utente, aggiornamenti software di terzi, e ogni altra condizione tecnica o ambientale. Di conseguenza, l\'Applicazione PUÒ non attivarsi, attivarsi in ritardo, disattivarsi in modo imprevisto o non funzionare affatto. L\'utente si impegna a NON fare affidamento esclusivo sull\'Applicazione e riconosce che l\'unica misura di sicurezza affidabile resta la propria condotta responsabile alla guida. Nei limiti consentiti dalla legge applicabile, nessun malfunzionamento, mancata attivazione o funzionamento parziale dell\'Applicazione potrà costituire fonte di responsabilità per lo Sviluppatore.'],
    ['Art. 4-bis — Dipendenza dal segnale GPS e sue limitazioni',
     'L\'utente riconosce e accetta espressamente che il funzionamento di Pharos dipende integralmente dalla disponibilità, dalla qualità e dalla precisione del segnale GPS ricevuto dal dispositivo. In presenza di segnale GPS debole, assente, disturbato o impreciso — condizione che può verificarsi, a titolo esemplificativo, in gallerie, parcheggi coperti, aree urbane con edifici alti, zone remote, in presenza di ostacoli, di condizioni atmosferiche avverse, o a causa delle caratteristiche hardware del singolo dispositivo — l\'Applicazione PUÒ non attivarsi, attivarsi in ritardo, disattivarsi, o funzionare in modo inaccurato o parziale, senza che ciò costituisca, nei limiti consentiti dalla legge applicabile, difetto dell\'Applicazione né fonte di responsabilità per lo Sviluppatore. La qualità della ricezione GPS è un fattore esterno non controllabile dallo Sviluppatore. L\'utente non deve fare affidamento sull\'Applicazione in condizioni di segnale GPS non ottimale.'],
    ['Art. 4-ter — Permessi di sistema e configurazione della localizzazione',
     'Il corretto funzionamento di Pharos richiede che all\'Applicazione sia concesso il permesso di accesso alla posizione nella modalità «Consenti sempre» (accesso in background). L\'utente riconosce e accetta che, qualora tale permesso sia concesso solo nella modalità «Consenti mentre usi l\'app» (accesso in primo piano), oppure sia successivamente revocato, limitato o modificato dal sistema operativo o dall\'utente stesso, l\'Applicazione NON sarà in grado di rilevare la guida quando lo schermo è spento o l\'Applicazione opera in background, e il blocco risulterà conseguentemente assente o limitato. Analogamente, le impostazioni di risparmio energetico, di ottimizzazione della batteria o di gestione dei processi in background proprie del dispositivo possono impedire il corretto funzionamento dell\'Applicazione. È ONERE ESCLUSIVO dell\'utente configurare correttamente tali permessi e impostazioni, secondo le indicazioni fornite dall\'Applicazione, e verificarne la persistenza nel tempo. Lo Sviluppatore declina ogni responsabilità per il mancato o parziale funzionamento dell\'Applicazione derivante da permessi non concessi nella modalità corretta, revocati o limitati, o da impostazioni di sistema che ne ostacolino l\'esecuzione.'],
    ['Art. 4-quater — Dipendenza dai sensori e dalle caratteristiche del singolo dispositivo',
     'Il riconoscimento della guida utilizza, oltre al GPS, i sensori di movimento del dispositivo (accelerometro, giroscopio, magnetometro), le cui caratteristiche costruttive, precisione, frequenza di campionamento e taratura variano da modello a modello e da produttore a produttore e non sono controllabili dallo Sviluppatore. L\'Applicazione apprende sul singolo dispositivo, nelle condizioni d\'uso del singolo utente (supporto, veicolo, abitudini): il suo comportamento può pertanto differire da un dispositivo all\'altro ed essere meno accurato nel periodo iniziale di apprendimento. Lo Sviluppatore non può prevedere né verificare il comportamento dell\'Applicazione su ogni modello di dispositivo. Malfunzionamenti, limitazioni o differenze di comportamento di sensori, ricevitore GPS, sistema operativo o personalizzazioni del produttore costituiscono fattori esterni all\'Applicazione.'],
    ['Art. 5 — L\'Applicazione non impedisce la distrazione — natura del blocco',
     'L\'utente riconosce e accetta che Pharos agisce ESCLUSIVAMENTE sul traffico dati di rete di determinate applicazioni, e NON impedisce in alcun modo la distrazione alla guida. In particolare, con Pharos attivo, il dispositivo resta pienamente utilizzabile per una molteplicità di attività potenzialmente distraenti, incluse, a titolo esemplificativo: la manipolazione fisica del telefono, la visualizzazione dello schermo, l\'uso di applicazioni offline, la digitazione, la consultazione di contenuti già presenti sul dispositivo, le chiamate vocali tradizionali. Pharos NON blocca il dispositivo, NON ne impedisce l\'uso, NON disattiva lo schermo e NON costituisce prova, presunzione o garanzia che il conducente non fosse distratto o non stesse utilizzando il dispositivo al momento di un eventuale sinistro. La presenza dell\'Applicazione installata o attiva su un dispositivo NON può in alcun modo essere invocata quale elemento probatorio o presuntivo circa la condotta del conducente.'],
    ['Art. 6 — Funzionamento della VPN locale e comunicazioni',
     'Per limitare il traffico dati mobili durante la guida, Pharos utilizza una VPN locale operante esclusivamente sul dispositivo dell\'utente, che NON trasmette, analizza, registra né condivide alcun dato con lo Sviluppatore o con terzi. Le chiamate vocali tradizionali (circuito CS) e le chiamate ai servizi di emergenza (112 e numeri equivalenti) non transitano attraverso la VPN e non sono bloccate dall\'Applicazione; la loro effettiva disponibilità dipende dalla rete telefonica, dalla copertura e dal dispositivo. L\'utente riconosce e accetta espressamente che, per contro, le comunicazioni che transitano sul traffico dati — tra cui messaggistica istantanea, chiamate VoIP (es. WhatsApp, FaceTime), notifiche e servizi basati su internet — VERRANNO INTERROTTE durante le sessioni di guida attive. Ciò costituisce comportamento intenzionale e necessario alla finalità dell\'Applicazione. Lo Sviluppatore declina ogni responsabilità per conseguenze di qualsiasi natura derivanti dalla mancata, ritardata o omessa ricezione o trasmissione di comunicazioni via dati durante le sessioni di guida, incluse eventuali comunicazioni urgenti o critiche. È onere esclusivo dell\'utente utilizzare i canali di comunicazione tradizionali (chiamata vocale, 112) per ogni esigenza urgente.'],
    ['Art. 7 — Non interferenza con dispositivi medici, di sicurezza o servizi critici',
     'L\'utente riconosce che il blocco del traffico dati operato da Pharos potrebbe interferire con il funzionamento di applicazioni o servizi di terzi che necessitano di connessione dati continua, inclusi, a titolo esemplificativo, dispositivi medici connessi, sistemi di monitoraggio sanitario, sistemi di chiamata di emergenza automatica (eCall) basati su dati, sistemi di sicurezza o telematici. È ONERE ESCLUSIVO dell\'utente valutare preventivamente la compatibilità dell\'Applicazione con ogni servizio critico da esso utilizzato e astenersi dall\'installare o attivare Pharos qualora ciò possa compromettere il funzionamento di tali servizi. Lo Sviluppatore declina ogni responsabilità per danni di qualsiasi natura derivanti da interferenze con servizi, dispositivi o applicazioni di terzi. L\'utente che dipenda da dispositivi medici o servizi critici connessi è espressamente sconsigliato dall\'utilizzare l\'Applicazione senza previa verifica di compatibilità.'],
    ['Art. 8 — App escluse dal blocco',
     'Sono escluse dal blocco, secondo il criterio funzionale «guida e ascolto» (resta libero ciò che serve alla guida o si usa ascoltando), le applicazioni di navigazione, le applicazioni di musica e audio, le applicazioni di emergenza, alcuni servizi per la strada (pedaggi, parcheggi, rifornimento e ricarica, pagamenti tramite il telefono) e alcuni servizi di sistema, il cui elenco è configurato dall\'Applicazione e potrebbe non essere esaustivo né aggiornato rispetto a tutte le applicazioni disponibili sul mercato. L\'utente riconosce che tale elenco è fornito senza garanzia di completezza o accuratezza, e che l\'inclusione o l\'esclusione di una specifica applicazione dal blocco non costituisce raccomandazione, certificazione o garanzia di sicurezza del suo utilizzo alla guida. Le applicazioni escluse dal blocco possono ricevere e mostrare le proprie notifiche anche durante la guida.'],
    ['Art. 9 — Consumo di risorse del dispositivo',
     'L\'utente riconosce e accetta che Pharos, per il proprio funzionamento, utilizza il sistema di posizionamento GPS e opera in background, con conseguente consumo di risorse del dispositivo, incluse batteria e capacità di elaborazione. Tale consumo è inerente e necessario alla finalità dell\'Applicazione. Lo Sviluppatore declina ogni responsabilità per il consumo di batteria, l\'usura del dispositivo, il consumo di traffico dati residuo o qualsiasi altro effetto sull\'hardware o sul software del dispositivo derivante dall\'uso normale dell\'Applicazione.'],
    ['Art. 10 — Uso conforme, limiti d\'età e contesti professionali',
     'L\'Applicazione è destinata a un uso personale e volontario da parte di soggetti maggiorenni in grado di prestare validamente il consenso alle presenti condizioni. La presente versione gratuita dell\'Applicazione NON è progettata né certificata per l\'uso in contesti professionali o regolamentati (quali autotrasporto, trasporto pubblico, flotte aziendali o attività soggette a specifiche normative di settore), per i quali possono trovare applicazione obblighi e strumenti specifici che l\'utente è tenuto a rispettare autonomamente. Lo Sviluppatore declina ogni responsabilità per l\'uso dell\'Applicazione in contesti non previsti, da parte di soggetti privi della capacità di prestare consenso, o in violazione di normative di settore applicabili all\'utente. Eventuali utilizzi professionali, ove previsti, sono disciplinati esclusivamente da separati accordi di licenza.'],
    ['Art. 11 — Interazione con l\'Applicazione alla guida',
     'L\'utente riconosce e accetta che QUALSIASI interazione con il dispositivo durante la guida — inclusa l\'interazione con l\'Applicazione stessa, la sua attivazione, disattivazione, configurazione o consultazione — costituisce potenziale fonte di distrazione ed è vietata dal Codice della Strada. L\'utente si impegna a effettuare ogni operazione sull\'Applicazione esclusivamente a veicolo fermo e in condizioni di sicurezza. Lo Sviluppatore declina ogni responsabilità per distrazioni, condotte o conseguenze derivanti dall\'interazione dell\'utente con l\'Applicazione o con il dispositivo durante la guida. La chiusura della sessione di guida soltanto a veicolo fermo e le eventuali attese temporali sono concepite proprio per disincentivare l\'interazione in movimento. L\'Applicazione prevede inoltre un gesto d\'emergenza che sospende il blocco per 15 minuti: esso è destinato esclusivamente a situazioni di emergenza, il suo utilizzo — come ogni interazione con il dispositivo durante la guida — avviene sotto l\'esclusiva responsabilità dell\'utente, e ogni uso è registrato localmente nel diario dell\'Applicazione.'],
    ['Art. 12 — Trattamento dei dati personali (Reg. UE 2016/679 — GDPR)',
     'Pharos non raccoglie, non trasmette e non condivide dati personali con lo Sviluppatore o con soggetti terzi. I dati eventualmente trattati (velocità e posizione GPS, utilizzate esclusivamente in tempo reale per il rilevamento della sessione di guida e mai archiviate; orari, durata, distanza e velocità massima stimata delle sessioni; statistiche dei sensori di movimento apprese sul dispositivo; impronte anonime e non reversibili delle reti Wi-Fi conosciute, calcolate con un codice casuale proprio dell\'installazione; diario tecnico di funzionamento; preferenze di configurazione) risiedono ESCLUSIVAMENTE e LOCALMENTE sul dispositivo dell\'utente e vengono eliminati definitivamente con la disinstallazione dell\'Applicazione o tramite le funzioni di cancellazione presenti nell\'Applicazione. Non è effettuato alcun trattamento automatizzato ai sensi dell\'art. 22 del Regolamento UE 2016/679. Fatto salvo quanto previsto di seguito per i rapporti inviati volontariamente, non esistendo alcuna trasmissione automatica di dati verso l\'esterno, l\'utente mantiene in ogni momento il pieno e integrale controllo dei propri dati, residenti unicamente sul proprio dispositivo. Il permesso di accesso alla posizione, incluso in background, è richiesto al solo fine tecnico del rilevamento della guida e non comporta alcuna raccolta o trasmissione di dati di localizzazione. Titolare del trattamento dei rapporti e dei messaggi inviati volontariamente dall\'utente è lo Sviluppatore identificato nella scheda dell\'Applicazione su Google Play, contattabile all\'indirizzo email ivi indicato. Su iniziativa esclusiva e volontaria dell\'utente, l\'Applicazione consente di inviare allo Sviluppatore, tramite l\'applicazione di posta elettronica dell\'utente, il diario tecnico di funzionamento («Invia rapporto»). Il diario non contiene posizioni geografiche; contiene orari, durate e chilometri dei tragitti e dati tecnici sul funzionamento dell\'Applicazione e del dispositivo. La base giuridica del trattamento è il consenso dell\'utente, espresso con l\'invio volontario del rapporto dopo l\'avviso mostrato dall\'Applicazione e revocabile in ogni momento chiedendone la cancellazione. I rapporti ricevuti sono utilizzati dallo Sviluppatore al solo fine di diagnosticare e correggere malfunzionamenti. Per l\'analisi tecnica possono essere elaborati, separati dall\'indirizzo del mittente e quindi privi di dati identificativi diretti, anche mediante strumenti informatici di fornitori di servizi che operano per conto dello Sviluppatore. Non sono venduti né comunicati a terzi per altre finalità, sono analizzati e cancellati nel più breve tempo possibile, e comunque entro 30 giorni dalla ricezione, o prima su richiesta dell\'utente inviata all\'indirizzo pharosapp.dev@gmail.com. Allo stesso modo, i messaggi inviati volontariamente dall\'utente allo Sviluppatore sono trattati al solo fine di rispondere. L\'utente può chiedere in ogni momento l\'accesso ai propri dati o la loro cancellazione scrivendo allo stesso indirizzo, e ha diritto di proporre reclamo al Garante per la protezione dei dati personali.'],
    ['Art. 13 — Natura meramente indicativa dei dati mostrati',
     'Velocità, distanze, durate e medie visualizzate dall\'Applicazione sono STIME calcolate a partire dal segnale GPS e dai sensori del dispositivo, fornite a titolo puramente indicativo. Esse NON costituiscono misurazioni certificate e NON hanno alcun valore probatorio, legale, fiscale o assicurativo. È espressamente vietato utilizzarle per finalità che richiedano misurazioni accurate o certificate (rimborsi chilometrici, contenziosi, verifiche assicurative, accertamenti di velocità o simili).'],
    ['Art. 14 — Valore delle espressioni utilizzate',
     'Il nome «Φάρος» (faro) e le espressioni utilizzate nell\'Applicazione, nella sua descrizione, nei materiali promozionali e nella scheda dello store hanno valore evocativo e descrittivo della finalità di ausilio contro la distrazione alla guida, e NON costituiscono in alcun modo garanzia, promessa o assicurazione di un risultato. Nessuna espressione può essere interpretata come garanzia di prevenzione di sinistri, incidenti o danni. Resta determinante la condotta responsabile del conducente.'],
    ['Art. 15 — Conformità alle policy delle piattaforme di distribuzione',
     'L\'Applicazione è distribuita nel rispetto delle policy delle piattaforme di distribuzione digitale. Il meccanismo di limitazione del traffico dati opera tramite le API di sistema ufficialmente previste dal sistema operativo (VpnService) e non altera, modifica, danneggia né accede al contenuto delle applicazioni di terzi, limitandosi a interromperne temporaneamente e localmente la connettività di rete durante le sessioni di guida. Lo Sviluppatore non è affiliato, sponsorizzato o approvato dai titolari delle applicazioni di terzi eventualmente citate, i cui marchi appartengono ai rispettivi proprietari e sono menzionati a soli fini descrittivi e funzionali.'],
    ['Art. 16 — Licenza open source',
     'Pharos è software libero distribuito con licenza GNU GPL-3.0. Il codice sorgente è pubblico e integralmente verificabile da chiunque, costituendo la massima garanzia di trasparenza circa il reale funzionamento dell\'Applicazione. Ogni versione derivata deve mantenere la medesima licenza open source. Le clausole di esclusione e limitazione di garanzia e responsabilità previste dalla licenza GPL-3.0 si intendono richiamate e integrate nel presente Disclaimer.'],
    ['Art. 17 — Limitazione di responsabilità',
     'Nei limiti massimi consentiti dalla legge applicabile, lo Sviluppatore non potrà in alcun caso essere ritenuto responsabile per danni diretti, indiretti, incidentali, consequenziali, punitivi o di qualsiasi altra natura (inclusi, a titolo esemplificativo, danni a persone, cose, terzi o perdite economiche) derivanti da o connessi all\'uso, all\'uso improprio, al malfunzionamento, alla mancata attivazione o all\'impossibilità di utilizzare l\'Applicazione. Trattandosi di software libero fornito gratuitamente e senza fine di lucro (eventuali donazioni volontarie non costituiscono corrispettivo della fornitura), l\'utente riconosce che tale esclusione e limitazione di responsabilità è ragionevole e proporzionata alla natura non onerosa della fornitura.'],
    ['Art. 18 — Accettazione, legge applicabile e lingua',
     'L\'uso dell\'Applicazione è subordinato all\'accettazione esplicita dei presenti termini, mostrati al primo avvio e a ogni loro modifica, la cui data di accettazione e il cui numero di revisione sono registrati localmente sul dispositivo. Il presente Disclaimer è regolato dalla legge italiana. Restano ferme e impregiudicate le tutele inderogabili eventualmente previste, a favore dell\'utente qualificabile come consumatore, dalla legge del luogo di residenza abituale del medesimo, ove più favorevoli. Per quanto non espressamente previsto, si rinvia alla normativa applicabile e alla licenza GNU GPL-3.0. Il presente Disclaimer è redatto in lingua italiana; in caso di divergenza tra il testo italiano e le sue traduzioni, prevale il testo italiano.'],
    ['Art. 19 — Modifiche al presente Disclaimer',
     'Il presente Disclaimer è identificato da un numero di revisione, indicato nell\'Applicazione insieme alla versione dell\'Applicazione a cui si riferisce. Lo Sviluppatore si riserva il diritto di modificarlo in occasione degli aggiornamenti dell\'Applicazione, in particolare quando nuove funzioni ne modifichino in modo rilevante il funzionamento o il trattamento dei dati. In caso di modifica, il testo aggiornato è presentato nuovamente all\'utente e l\'uso dell\'Applicazione prosegue soltanto dopo la sua accettazione esplicita. Il testo vigente è consultabile in qualsiasi momento all\'interno dell\'Applicazione.'],
    ['Art. 20 — Clausola di salvaguardia (severability)',
     'Qualora una o più clausole del presente Disclaimer fossero ritenute invalide, nulle o inapplicabili da un\'autorità competente, le restanti clausole conserveranno piena validità ed efficacia. La clausola invalida sarà interpretata o sostituita nella misura minima necessaria a renderla valida, preservandone per quanto possibile la finalità originaria.'],
  ];

  static const _enSections = [
    ['Art. 1 — Purpose and nature of the Application',
     'Pharos is a free, open-source mobile application designed as an aid against distraction while driving: it automatically and approximately recognises driving sessions through the GPS signal and the device\'s motion sensors and, during those sessions, limits the data traffic of certain applications by the user\'s voluntary choice. Pharos is NOT a homologated, certified or approved safety device under any applicable regulation, and does NOT replace, supplement or modify in any way the safety measures required by the Highway Code or by any other applicable law. The Application constitutes a merely voluntary and ancillary aid, devoid of any certifying value or guarantee of result.'],
    ['Art. 2 — Sole responsibility of the driver',
     'Use of Pharos does not relieve the driver of any civil, criminal or administrative liability arising from operating the vehicle. The driver is and remains at all times the SOLE and EXCLUSIVE party responsible for their own driving conduct, for compliance with the Highway Code (Italian Legislative Decree 285/1992 as amended) and with any local, national or international regulation applicable at the place of use. The duty of prudence, attention and diligence while driving remains entirely and exclusively with the driver, irrespective of the installation, activation or functioning of the Application.'],
    ['Art. 3 — No warranties and provision «as is»',
     'To the maximum extent permitted by applicable law, the Application is provided «as is» and «as available», without warranties of any kind, express or implied, including, by way of example and without limitation, warranties of merchantability, fitness for a particular purpose, continuity, accuracy or absence of errors. The Developer does not warrant that the Application is free of defects, that it will operate without interruptions, delays or malfunctions, that it will activate or deactivate correctly in every circumstance, nor that it is compatible with every device, operating system, software version or configuration. The entire risk arising from use of the Application rests exclusively with the user.'],
    ['Art. 4 — Exclusion of reliance — the Application may fail to activate or may fail',
     'The user expressly acknowledges and accepts that the functioning of Pharos depends on technical factors beyond the Developer\'s control, including: the availability and accuracy of the GPS signal, the operating system\'s background process management policies, the device\'s power-saving settings, the revocation of permissions by the system or the user, third-party software updates, and any other technical or environmental condition. Consequently, the Application MAY fail to activate, activate late, deactivate unexpectedly or not work at all. The user undertakes NOT to rely exclusively on the Application and acknowledges that the only reliable safety measure remains their own responsible driving conduct. To the extent permitted by applicable law, no malfunction, failure to activate or partial functioning of the Application may give rise to liability on the part of the Developer.'],
    ['Art. 4-bis — Dependence on the GPS signal and its limitations',
     'The user expressly acknowledges and accepts that the functioning of Pharos depends entirely on the availability, quality and accuracy of the GPS signal received by the device. Where the GPS signal is weak, absent, disturbed or imprecise — a condition that may occur, by way of example, in tunnels, covered car parks, urban areas with tall buildings, remote areas, in the presence of obstacles, in adverse weather conditions, or because of the hardware characteristics of the individual device — the Application MAY fail to activate, activate late, deactivate, or operate inaccurately or partially, without this constituting, to the extent permitted by applicable law, a defect of the Application or giving rise to liability on the part of the Developer. GPS reception quality is an external factor beyond the Developer\'s control. The user must not rely on the Application in conditions of suboptimal GPS signal.'],
    ['Art. 4-ter — System permissions and location configuration',
     'The correct functioning of Pharos requires that the Application be granted location access permission in the «Allow all the time» mode (background access). The user acknowledges and accepts that, where such permission is granted only in the «Allow while using the app» mode (foreground access), or is subsequently revoked, restricted or modified by the operating system or by the user, the Application will NOT be able to detect driving when the screen is off or the Application is running in the background, and the block will consequently be absent or limited. Likewise, the device\'s power-saving settings, battery optimisation or background process management may prevent the Application from functioning correctly. It is the user\'s EXCLUSIVE responsibility to configure such permissions and settings correctly, following the guidance provided by the Application, and to verify that they persist over time. The Developer disclaims all liability for the failure or partial functioning of the Application arising from permissions not granted in the correct mode, revoked or restricted, or from system settings that hinder its execution.'],
    ['Art. 4-quater — Dependence on sensors and on the characteristics of the individual device',
     'In addition to GPS, driving recognition uses the device\'s motion sensors (accelerometer, gyroscope, magnetometer), whose construction, accuracy, sampling rate and calibration vary from model to model and from manufacturer to manufacturer and are beyond the Developer\'s control. The Application learns on the individual device, under the individual user\'s conditions of use (holder, vehicle, habits): its behaviour may therefore differ from one device to another and be less accurate during the initial learning period. The Developer cannot foresee or verify the behaviour of the Application on every device model. Malfunctions, limitations or differences in the behaviour of sensors, GPS receiver, operating system or manufacturer customisations are factors external to the Application.'],
    ['Art. 5 — The Application does not prevent distraction — nature of the block',
     'The user acknowledges and accepts that Pharos acts EXCLUSIVELY on the network data traffic of certain applications, and does NOT in any way prevent distraction while driving. In particular, with Pharos active, the device remains fully usable for a multitude of potentially distracting activities, including, by way of example: physically handling the phone, looking at the screen, using offline applications, typing, consulting content already on the device, traditional voice calls. Pharos does NOT lock the device, does NOT prevent its use, does NOT turn off the screen and does NOT constitute proof, presumption or guarantee that the driver was not distracted or was not using the device at the time of any incident. The presence of the Application installed or active on a device may NOT in any way be invoked as evidence or as a presumption regarding the driver\'s conduct.'],
    ['Art. 6 — Local VPN operation and communications',
     'In order to limit mobile data traffic while driving, Pharos uses a local VPN operating exclusively on the user\'s device, which does NOT transmit, analyse, record or share any data with the Developer or with third parties. Traditional voice calls (CS circuit) and calls to emergency services (112 and equivalent numbers) do not pass through the VPN and are not blocked by the Application; their actual availability depends on the telephone network, coverage and the device. The user expressly acknowledges and accepts that, conversely, communications travelling over data traffic — including instant messaging, VoIP calls (e.g. WhatsApp, FaceTime), notifications and internet-based services — WILL BE INTERRUPTED during active driving sessions. This constitutes intentional behaviour necessary to the purpose of the Application. The Developer disclaims all liability for consequences of any nature arising from the failure, delay or omission in receiving or sending data-based communications during driving sessions, including any urgent or critical communications. It is the user\'s exclusive responsibility to use traditional communication channels (voice call, 112) for any urgent need.'],
    ['Art. 7 — Non-interference with medical, safety or critical-service devices',
     'The user acknowledges that the data traffic block operated by Pharos could interfere with the functioning of third-party applications or services requiring a continuous data connection, including, by way of example, connected medical devices, health monitoring systems, data-based automatic emergency call systems (eCall), security or telematics systems. It is the user\'s EXCLUSIVE responsibility to assess in advance the compatibility of the Application with any critical service they use, and to refrain from installing or activating Pharos where this could compromise the functioning of such services. The Developer disclaims all liability for damages of any nature arising from interference with third-party services, devices or applications. Users who depend on connected medical devices or critical services are expressly advised not to use the Application without a prior compatibility check.'],
    ['Art. 8 — Apps excluded from the block',
     'Excluded from the block, according to the functional criterion «driving and listening» (what serves the driving or is used by listening stays free), are navigation applications, music and audio applications, emergency applications, some road services (tolls, parking, refuelling and charging, payments by phone) and some system services, the list of which is configured by the Application and may be neither exhaustive nor up to date with respect to all applications available on the market. The user acknowledges that such list is provided without warranty of completeness or accuracy, and that the inclusion or exclusion of a specific application from the block does not constitute a recommendation, certification or guarantee that using it while driving is safe. Applications excluded from the block may receive and display their own notifications while driving.'],
    ['Art. 9 — Consumption of device resources',
     'The user acknowledges and accepts that Pharos, in order to function, uses the GPS positioning system and operates in the background, with consequent consumption of device resources, including battery and processing capacity. Such consumption is inherent and necessary to the purpose of the Application. The Developer disclaims all liability for battery consumption, device wear, residual data traffic consumption or any other effect on the device\'s hardware or software arising from normal use of the Application.'],
    ['Art. 10 — Compliant use, age limits and professional contexts',
     'The Application is intended for personal and voluntary use by persons of legal age able to validly give consent to these conditions. This free version of the Application is NOT designed or certified for use in professional or regulated contexts (such as road haulage, public transport, corporate fleets or activities subject to specific sector regulations), for which specific obligations and tools may apply that the user is required to comply with independently. The Developer disclaims all liability for use of the Application in unintended contexts, by persons lacking the capacity to give consent, or in breach of sector regulations applicable to the user. Any professional uses, where provided for, are governed exclusively by separate licence agreements.'],
    ['Art. 11 — Interaction with the Application while driving',
     'The user acknowledges and accepts that ANY interaction with the device while driving — including interaction with the Application itself, its activation, deactivation, configuration or consultation — constitutes a potential source of distraction and is prohibited by the Highway Code. The user undertakes to carry out any operation on the Application exclusively with the vehicle stationary and in conditions of safety. The Developer disclaims all liability for distractions, conduct or consequences arising from the user\'s interaction with the Application or with the device while driving. Ending the driving session only when the vehicle is stationary and any waiting times are designed precisely to discourage interaction while in motion. The Application also provides an emergency gesture that suspends the block for 15 minutes: it is intended exclusively for emergency situations, its use — like any interaction with the device while driving — takes place under the user\'s sole responsibility, and every use is recorded locally in the Application\'s log.'],
    ['Art. 12 — Processing of personal data (EU Reg. 2016/679 — GDPR)',
     'Pharos does not collect, transmit or share personal data with the Developer or with third parties. Any data processed (GPS speed and position, used exclusively in real time for driving session detection and never stored; times, duration, distance and estimated maximum speed of sessions; motion-sensor statistics learned on the device; anonymous and irreversible fingerprints of known Wi-Fi networks, computed with a random code specific to the installation; technical operating log; configuration preferences) resides EXCLUSIVELY and LOCALLY on the user\'s device and is permanently deleted upon uninstalling the Application or via the deletion functions provided in the Application. No automated processing within the meaning of Art. 22 of EU Regulation 2016/679 is carried out. Without prejudice to the provisions below on voluntarily sent reports, as there is no automatic transmission of data to the outside, the user retains at all times full and complete control of their own data, residing solely on their own device. The location access permission, including in the background, is requested solely for the technical purpose of detecting driving and entails no collection or transmission of location data. The data controller for reports and messages voluntarily sent by the user is the Developer identified in the Application\'s Google Play listing, reachable at the email address indicated there. On the user\'s sole and voluntary initiative, the Application allows the technical operating log to be sent to the Developer through the user\'s email application («Send report»). The log contains no geographic positions; it contains times, durations and kilometres of trips and technical data on the functioning of the Application and of the device. The legal basis for the processing is the user\'s consent, expressed by voluntarily sending the report after the notice shown by the Application and revocable at any time by requesting its deletion. Reports received are used by the Developer solely to diagnose and correct malfunctions. For technical analysis they may be processed, separated from the sender\'s address and therefore free of direct identifiers, including by means of IT tools of service providers acting on behalf of the Developer. They are not sold or disclosed to third parties for other purposes; they are analysed and deleted as soon as possible, and in any case within 30 days of receipt, or earlier at the user\'s request sent to pharosapp.dev@gmail.com. Likewise, messages voluntarily sent by the user to the Developer are processed solely in order to reply. The user may at any time request access to or deletion of their data by writing to the same address, and has the right to lodge a complaint with the Italian Data Protection Authority (Garante per la protezione dei dati personali).'],
    ['Art. 13 — Merely indicative nature of the data displayed',
     'Speeds, distances, durations and averages displayed by the Application are ESTIMATES calculated from the GPS signal and the device\'s sensors, provided for purely indicative purposes. They do NOT constitute certified measurements and have no evidential, legal, fiscal or insurance value. Their use for purposes requiring accurate or certified measurements (mileage reimbursements, disputes, insurance checks, speed assessments or the like) is expressly prohibited.'],
    ['Art. 14 — Value of the expressions used',
     'The name «Φάρος» (lighthouse) and the expressions used in the Application, in its description, in promotional materials and in the store listing are evocative and descriptive of its purpose as an aid against distraction while driving, and do NOT in any way constitute a warranty, promise or assurance of a result. No expression may be interpreted as a guarantee of preventing accidents, incidents or damages. The driver\'s responsible conduct remains decisive.'],
    ['Art. 15 — Compliance with distribution platform policies',
     'The Application is distributed in compliance with the policies of digital distribution platforms. The data traffic limitation mechanism operates through the system APIs officially provided by the operating system (VpnService) and does not alter, modify, damage or access the content of third-party applications, merely interrupting their network connectivity temporarily and locally during driving sessions. The Developer is not affiliated with, sponsored by or endorsed by the owners of any third-party applications mentioned, whose trademarks belong to their respective owners and are referred to solely for descriptive and functional purposes.'],
    ['Art. 16 — Open-source licence',
     'Pharos is free software distributed under the GNU GPL-3.0 licence. The source code is public and fully verifiable by anyone, constituting the highest guarantee of transparency as to the Application\'s actual functioning. Every derivative version must retain the same open-source licence. The warranty and liability exclusion and limitation clauses set out in the GPL-3.0 licence are hereby incorporated by reference into this Disclaimer.'],
    ['Art. 17 — Limitation of liability',
     'To the maximum extent permitted by applicable law, the Developer shall in no event be held liable for direct, indirect, incidental, consequential, punitive or any other damages (including, by way of example, damage to persons, property, third parties or economic loss) arising from or connected with the use, misuse, malfunction, failure to activate or inability to use the Application. This being free software provided free of charge and on a non-profit basis (any voluntary donations do not constitute consideration for the provision), the user acknowledges that such exclusion and limitation of liability is reasonable and proportionate to the gratuitous nature of the provision.'],
    ['Art. 18 — Acceptance, applicable law and language',
     'Use of the Application is subject to explicit acceptance of these terms, shown at first launch and at every amendment, the date of acceptance and revision number of which are recorded locally on the device. This Disclaimer is governed by Italian law. Any mandatory protections provided, in favour of a user qualifying as a consumer, by the law of their country of habitual residence, where more favourable, remain unaffected. For anything not expressly provided for, reference is made to applicable law and to the GNU GPL-3.0 licence. This Disclaimer is drafted in Italian; in the event of any discrepancy between the Italian text and its translations, the Italian text prevails.'],
    ['Art. 19 — Amendments to this Disclaimer',
     'This Disclaimer is identified by a revision number, shown in the Application together with the version of the Application to which it refers. The Developer reserves the right to amend it in connection with updates to the Application, in particular when new functions significantly change its operation or the processing of data. In the event of an amendment, the updated text is presented to the user again and use of the Application continues only after its explicit acceptance. The text in force may be consulted at any time within the Application.'],
    ['Art. 20 — Severability clause',
     'Should one or more clauses of this Disclaimer be held invalid, void or unenforceable by a competent authority, the remaining clauses shall retain full force and effect. The invalid clause shall be construed or replaced to the minimum extent necessary to render it valid, preserving as far as possible its original purpose.'],
  ];
}

class LocationGuideScreen extends StatelessWidget {
  const LocationGuideScreen({super.key});

  Widget _step(String n, String text, bool dark) => Padding(
    padding: const EdgeInsets.only(bottom: 16),
    child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Container(width: 28, height: 28, alignment: Alignment.center,
        decoration: const BoxDecoration(color: kEmerald, shape: BoxShape.circle),
        child: Text(n, style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 14))),
      const SizedBox(width: 14),
      Expanded(child: Padding(padding: const EdgeInsets.only(top: 3),
        child: Text(text, style: TextStyle(fontSize: 14.5, height: 1.4, color: dark ? Colors.white.withOpacity(0.9) : Colors.black87)))),
    ]),
  );

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    return Scaffold(
      appBar: AppBar(title: Text(L.t('locguide_title')), backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: Column(children: [
        Expanded(child: SingleChildScrollView(padding: const EdgeInsets.fromLTRB(24, 28, 24, 16), child:
          Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            const Center(child: Icon(Icons.location_on, color: kEmerald, size: 44)),
            const SizedBox(height: 18),
            Text(L.t('locguide_intro'), style: TextStyle(fontSize: 14, height: 1.55, color: dark ? Colors.white.withOpacity(0.85) : Colors.black87)),
            const SizedBox(height: 24),
            _step('1', L.t('locguide_s1'), dark),
            _step('2', L.t('locguide_s2'), dark),
            _step('3', L.t('locguide_s3'), dark),
            const SizedBox(height: 8),
            Container(padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(color: kEmerald.withOpacity(0.08), borderRadius: BorderRadius.circular(12)),
              child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Icon(Icons.lock_outline, size: 18, color: dark ? kEmeraldLt : kEmerald),
                const SizedBox(width: 10),
                Expanded(child: Text(L.t('locguide_note'), style: TextStyle(fontSize: 14, height: 1.45, color: dark ? Colors.white.withOpacity(0.8) : Colors.black.withOpacity(0.7)))),
              ])),
          ])),
        ),
        Padding(padding: const EdgeInsets.fromLTRB(24, 8, 24, 8), child: SizedBox(width: double.infinity, child: ElevatedButton.icon(
          style: ElevatedButton.styleFrom(backgroundColor: kEmerald, foregroundColor: Colors.white,
            padding: const EdgeInsets.symmetric(vertical: 15), shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14))),
          onPressed: () async { await openAppSettings(); },
          icon: const Icon(Icons.settings, size: 20),
          label: Text(L.t('locguide_btn'), style: const TextStyle(fontSize: 15, fontWeight: FontWeight.bold))))),
        Padding(padding: const EdgeInsets.only(bottom: 10), child: TextButton(
          onPressed: () => Navigator.pop(context),
          child: Text(L.t('locguide_close'), style: TextStyle(color: dark ? Colors.grey.shade400 : Colors.grey.shade600)))),
      ])),
    );
  }
}

class LighthouseIcon extends StatelessWidget {
  final double size;
  const LighthouseIcon({super.key, this.size = 22});
  @override
  Widget build(BuildContext context) =>
    CustomPaint(size: Size(size * 0.9, size), painter: _LighthousePainter());
}

class _LighthousePainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size s) {
    final w = s.width, h = s.height;

    final beam = Paint()..color = kGold.withOpacity(0.55);
    canvas.drawPath(Path()
      ..moveTo(w * 0.50, h * 0.16)
      ..lineTo(0, h * 0.02)..lineTo(0, h * 0.30)..close(), beam);
    canvas.drawPath(Path()
      ..moveTo(w * 0.50, h * 0.16)
      ..lineTo(w, h * 0.02)..lineTo(w, h * 0.30)..close(), beam);

    canvas.drawCircle(Offset(w * 0.50, h * 0.16), w * 0.10, Paint()..color = kGold);

    final tower = Paint()..color = Colors.white;
    canvas.drawPath(Path()
      ..moveTo(w * 0.40, h * 0.24)..lineTo(w * 0.60, h * 0.24)
      ..lineTo(w * 0.68, h * 0.88)..lineTo(w * 0.32, h * 0.88)..close(), tower);

    final band = Paint()..color = kGold.withOpacity(0.9)..strokeWidth = h * 0.07;
    canvas.drawLine(Offset(w * 0.385, h * 0.42), Offset(w * 0.615, h * 0.42), band);
    canvas.drawLine(Offset(w * 0.355, h * 0.64), Offset(w * 0.645, h * 0.64), band);

    canvas.drawRect(Rect.fromLTWH(w * 0.24, h * 0.88, w * 0.52, h * 0.10), tower);
  }
  @override
  bool shouldRepaint(covariant CustomPainter old) => false;
}

class ApprendimentoScreen extends StatefulWidget {
  const ApprendimentoScreen({super.key});

  static String _nomeFamiglia(String f, bool it) => switch (f) {
    'R' => it ? 'R — Rotazione per assi' : 'R — Rotation by axes',
    'A' => it ? 'A — Rotazione totale' : 'A — Total rotation',
    'LAT' => it ? 'LAT — Accelerazione laterale' : 'LAT — Lateral acceleration',
    'T' => it ? 'T — Rotazione lenta' : 'T — Slow rotation',
    'V' => it ? 'V — Stabilità della vibrazione' : 'V — Vibration steadiness',
    _ => f,
  };

  static String _sensoFamiglia(String f, bool it) => switch (f) {
    'R' => it ? 'Quanto spesso il telefono gira attorno alla verticale o si inclina.' : 'How often the phone turns about the vertical or tilts.',
    'A' => it ? 'Quanto spesso il telefono ruota, in qualunque direzione.' : 'How often the phone rotates, in any direction.',
    'LAT' => it ? 'Quanto il telefono è spinto di lato rispetto alla direzione di marcia, come in curva.' : 'How much the phone is pushed sideways to the direction of travel, as in a bend.',
    'T' => it ? 'Quanto è lenta la rotazione attorno alla verticale: in auto cambia in secondi (sterzo, curve), in mano a scatti.' : 'How slow the rotation about the vertical is: in a car it changes over seconds (steering, bends), in a hand in jerks.',
    'V' => it ? 'Quanto resta costante la vibrazione nell\'ultimo minuto: motore e strada la tengono stabile.' : 'How steady the vibration stays over the last minute: engine and road keep it stable.',
    _ => '',
  };
  static String _formulaFamiglia(String f, bool it) => switch (f) {
    'R' => it
        ? 'R = ½ (f_z + f_h)\n\nf_z = frazione dei campioni della finestra (circa 2 s) con |ω_z| > 0,01 rad/s; ω_z = rotazione attorno alla verticale (curve).\nf_h = la stessa frazione per |ω_h|, la rotazione orizzontale (inclinazioni).\n0,01 rad/s = fondo del giroscopio: sotto, il telefono è fermo.'
        : 'R = ½ (f_z + f_h)\n\nf_z = fraction of the window samples (about 2 s) with |ω_z| > 0.01 rad/s; ω_z = rotation about the vertical (bends).\nf_h = the same fraction for |ω_h|, the horizontal rotation (tilts).\n0.01 rad/s = gyroscope floor: below it the phone is still.',
    'A' => it
        ? 'A = frazione dei campioni con |ω| > 0,01 rad/s\n\n|ω| = √(ω_E² + ω_N² + ω_z²) = rotazione totale, in qualunque direzione.\nSempre A ≥ R. A = 0: telefono fermo.'
        : 'A = fraction of samples with |ω| > 0.01 rad/s\n\n|ω| = √(ω_E² + ω_N² + ω_z²) = total rotation, in any direction.\nAlways A ≥ R. A = 0: phone still.',
    'LAT' => it
        ? 'LAT = log₁₀(ā_lat + 0,01)\n\nā_lat = media di |a_lat| nella finestra [m/s²].\na_lat = accelerazione orizzontale perpendicolare alla direzione di marcia. In curva, senza slittamento: a_lat = v · ω_z.\n0,01 m/s² = risoluzione: evita il logaritmo di zero.\nScala logaritmica perché l\'ampiezza è moltiplicativa: +1 = dieci volte di più.'
        : 'LAT = log₁₀(ā_lat + 0.01)\n\nā_lat = mean of |a_lat| in the window [m/s²].\na_lat = horizontal acceleration perpendicular to the direction of travel. In a bend without slip: a_lat = v · ω_z.\n0.01 m/s² = resolution: avoids the log of zero.\nLog scale because amplitude is multiplicative: +1 = ten times more.',
    'T' => it
        ? 'T = mediana di ρ sugli ultimi 60 s (almeno 10 finestre)\n\nρ = picco dell\'autocorrelazione dell\'imbardata ω_z fra 0,4 e 0,7 s di ritardo, calcolata su una griglia comune di circa 20 Hz (medie a blocchi di ~50 ms: uguale su ogni telefono, e filtra il rumore del giroscopio).\nNumero puro fra 0 e 1: vicino a 1 = rotazione lenta e regolare.\n\nDalla 3.4.0 niente più √n: dipendeva dalla frequenza di campionamento del telefono.'
        : 'T = median of ρ over the last 60 s (at least 10 windows)\n\nρ = peak autocorrelation of the yaw rate ω_z between 0.4 and 0.7 s lag, computed on a common grid of about 20 Hz (block means of ~50 ms: the same on every phone, and it filters gyroscope noise).\nPure number between 0 and 1: close to 1 = slow, regular rotation.\n\nSince 3.4.0 no more √n: it depended on the phone\'s sampling rate.',
    'V' => it
        ? 'V = Q₇₅ − Q₂₅ di log₁₀(σ_a / σ_0) sugli ultimi 60 s (almeno 10 finestre)\n\nσ_a = deviazione standard del modulo dell\'accelerazione in una finestra.\nσ_0 = la stessa a telefono fermo, imparata da questo telefono.\nQ₇₅ − Q₂₅ = scarto interquartile: quanto varia la vibrazione nel minuto. Piccolo = vibrazione stabile (motore, strada); grande = a scatti (mano, passi).'
        : 'V = Q₇₅ − Q₂₅ of log₁₀(σ_a / σ_0) over the last 60 s (at least 10 windows)\n\nσ_a = standard deviation of the acceleration magnitude in a window.\nσ_0 = the same with the phone still, learned by this phone.\nQ₇₅ − Q₂₅ = interquartile range: how much the vibration varies within the minute. Small = steady vibration (engine, road); large = jerky (hand, steps).',
    _ => '',
  };
  static String _testoNumeri(bool it) => it
      ? 'LE CLASSI\n'
        'V = in auto (lo dimostra il GPS sopra 5 m/s).\n'
        'N fermo = non in auto, telefono quasi immobile.\n'
        'N in movimento = non in auto, telefono che ruota (passi, mano): lo dimostrano il Wi-Fi fermo, i passi o il cammino. Dalla 3.8.3 il GPS lento da solo non insegna più nulla: un\'auto ferma resta un\'auto.\n\n'
        'I SIMBOLI\n'
        'μ = media della grandezza in una classe.\n'
        'σ² = dispersione (varianza) delle finestre attorno a μ.\n'
        'τ² = quanto cambia μ da un tragitto all\'altro (DerSimonian-Laird). "Ignoto" finché i tragitti sono meno di 2.\n'
        'Informazione = finestre INDIPENDENTI equivalenti: finestre vicine si somigliano e contano meno. Servono almeno 25 per classe (errore della media ≤ σ/5).\n'
        'k = tragitti che hanno contribuito.\n\n'
        'LA SEPARAZIONE\n'
        'd′ = |μ_V − μ_N| / √[(σ_V² + τ_V² + σ_N² + τ_N²) / 2]\n'
        'quante dispersioni totali separano "in auto" da "non in auto", contando anche la variazione fra tragitti.\n'
        'Distinte se d′ ≥ 2,15 = √(2·ln100 / 2): due famiglie concordi, ognuna così separata, danno un\'evidenza di 100 a 1.\n\n'
        'DECIDE = informazione ≥ 25, τ² noto e d′ ≥ 2,15. Solo allora una famiglia ha voce. '
        'NON SEPARA QUI = informazione ≥ 25 e τ² noto, ma d′ < 2,15: su questo telefono quella grandezza non distingue. '
        'Il modello è MATURO quando almeno 2 famiglie decidono e il telefono è stato quasi sempre (almeno l\'80% del tempo) in situazioni che il modello conosce. '
        'Contro "N in movimento" nessuna decisione cambia ancora: è la misura onesta di cosa il telefono sa distinguere senza GPS.'
      : 'THE CLASSES\n'
        'V = in the car (the GPS shows it above 5 m/s).\n'
        'N still = not in the car, phone almost motionless.\n'
        'N moving = not in the car, phone rotating (steps, hand): shown by steady Wi-Fi, steps or walking. Since 3.8.3 slow GPS alone teaches nothing any more: a stopped car is still a car.\n\n'
        'THE SYMBOLS\n'
        'μ = mean of the quantity in a class.\n'
        'σ² = spread (variance) of the windows around μ.\n'
        'τ² = how much μ changes from one trip to another (DerSimonian-Laird). "Unknown" until there are 2 trips.\n'
        'Information = equivalent INDEPENDENT windows: nearby windows are alike and count less. At least 25 per class (error of the mean ≤ σ/5).\n'
        'k = trips that contributed.\n\n'
        'THE SEPARATION\n'
        'd′ = |μ_V − μ_N| / √[(σ_V² + τ_V² + σ_N² + τ_N²) / 2]\n'
        'how many total spreads separate "in car" from "not in car", including the variation between trips.\n'
        'Distinct if d′ ≥ 2.15 = √(2·ln100 / 2): two agreeing families, each this far apart, give 100-to-1 evidence.\n\n'
        'DECIDES = information ≥ 25, known τ² and d′ ≥ 2.15. Only then does a family have a say. '
        'DOES NOT SEPARATE HERE = information ≥ 25 and known τ², but d′ < 2.15: on this phone that quantity does not tell them apart. '
        'The model is MATURE when at least 2 families decide and the phone has almost always (at least 80% of the time) been in situations the model knows. '
        'Against "N moving" no decision changes yet: it is the honest measure of what the phone can tell apart without GPS.';

  static String _num(dynamic x, {int dec = 0}) {
    if (x is num && x.isFinite) return x.toStringAsFixed(dec);
    return '—';
  }

  static Widget _riga(String etichetta, dynamic d, bool matura, bool it) {
    return Text('$etichetta: d′ ${_num(d, dec: 2)} · '
        '${matura ? (it ? 'distinte' : 'distinct') : (it ? 'non ancora' : 'not yet')}',
        style: TextStyle(fontSize: 12, color: matura ? kEmerald : null,
            fontWeight: matura ? FontWeight.w600 : FontWeight.normal));
  }

  static String _statoNuovo(Map<String, dynamic> f) {
    final n = f['nuovoStato'];
    if (n is String) return n;
    if (f['matura'] == true) return 'VALIDATA';
    return (f['motivo'] ?? '').toString() == 'SEPARAZIONE' ? 'NON_SEPARA' : 'INIZIALE';
  }

  static bool inListaPrincipale(Map<String, dynamic> f) => _statoNuovo(f) != 'NON_SEPARA' || f['usataDalMotore'] == true;

  static Widget _rigaFamiglia(BuildContext context, Map<String, dynamic> f, bool it) {
    final st = _statoNuovo(f);
    final decide = st == 'VALIDATA';
    final nonSepara = st == 'NON_SEPARA';
    final usata = f['usataDalMotore'] == true;
    final conflitto = nonSepara && usata;
    final nome = _nomeFamiglia('${f['famiglia']}', it);
    final esteso = nome.contains(' — ') ? nome.substring(nome.indexOf(' — ') + 3) : nome;
    final stato = decide ? (it ? 'Decide' : 'Decides')
        : nonSepara ? (it ? 'Non serve qui' : 'Not needed here')
        : (it ? 'Sta imparando' : 'Learning');
    final colore = decide ? kVerdeStato : (nonSepara ? Colors.blueGrey : Colors.grey);
    final sotto = conflitto
        ? Text(L.t('esp_conflitto'), style: TextStyle(fontSize: 12.5, color: Colors.orange.shade800, fontWeight: FontWeight.w600))
        : (usata ? Text(L.t('esp_usa'), style: const TextStyle(fontSize: 12.5, color: kVerdeStato)) : null);
    return Riga(titolo: esteso,
      info: '${_sensoFamiglia('${f['famiglia']}', it)}\n\n${_formulaFamiglia('${f['famiglia']}', it)}',
      destra: Text(stato, style: TextStyle(fontSize: 13.5, color: colore, fontWeight: FontWeight.w600)),
      sotto: sotto);
  }

  static Widget _famiglia(BuildContext context, Map<String, dynamic> f, bool it) {
    final nV = f['nInfoV']; final nN = f['nInfoN']; final nM = f['nInfoMoto'];
    final nZero = (f['nZero'] is num) ? (f['nZero'] as num).toDouble() : 25.0;
    double minimo = double.nan;
    if (nV is num && nN is num && nV.isFinite && nN.isFinite) minimo = nV < nN ? nV.toDouble() : nN.toDouble();
    final double frazione = minimo.isFinite ? (minimo / nZero).clamp(0.0, 1.0).toDouble() : 0.0;
    final matura = f['matura'] == true;
    final maturaMoto = f['maturaMoto'] == true;
    final codice = (f['motivo'] ?? '').toString();

    final nonSepara = !matura && codice == 'SEPARAZIONE';
    final colore = matura ? kEmerald : (nonSepara ? Colors.blueGrey : Colors.grey);
    final statoFam = matura ? (it ? 'DECIDE' : 'DECIDES')
        : nonSepara ? (it ? 'NON SEPARA QUI' : 'DOES NOT SEPARATE HERE')
        : (it ? 'STA IMPARANDO' : 'LEARNING');
    final motivo = switch (codice) {
      'NUMEROSITA'  => it ? 'poca informazione indipendente (servono più tragitti)' : 'too little independent information (more trips needed)',
      'REPLICAZIONE'=> it ? 'variabilità fra tragitti non ancora nota (servono 2 tragitti)' : 'variability between trips not yet known (2 trips needed)',
      'SEPARAZIONE' => it ? 'veicolo e non-veicolo non ancora abbastanza distinti' : 'vehicle and non-vehicle not yet distinct enough',
      _ => '',
    };
    return Card(child: Padding(padding: const EdgeInsets.all(14), child: Column(
      crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(mainAxisAlignment: MainAxisAlignment.spaceBetween, children: [
          Expanded(child: Text(_nomeFamiglia('${f['famiglia']}', it),
              style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600))),
          IconButton(icon: const Icon(Icons.info_outline, size: 18), visualDensity: VisualDensity.compact,
            onPressed: () => mostraInfo(context, _nomeFamiglia('${f['famiglia']}', it),
                _formulaFamiglia('${f['famiglia']}', it))),
          Text(statoFam, style: TextStyle(fontSize: 12, color: colore, fontWeight: FontWeight.w600)),
        ]),
        Text(_sensoFamiglia('${f['famiglia']}', it), style: const TextStyle(fontSize: 11.5, color: Colors.grey)),
        const SizedBox(height: 8),
        ClipRRect(borderRadius: BorderRadius.circular(4), child: LinearProgressIndicator(
          value: frazione, minHeight: 7,
          backgroundColor: colore.withOpacity(0.15),
          valueColor: AlwaysStoppedAnimation<Color>(colore))),
        const SizedBox(height: 6),
        Text('${it ? 'Informazione' : 'Information'}: V ${_num(nV)} · N ${_num(nN)} · '
             '${it ? 'in movimento' : 'moving'} ${_num(nM)} (${it ? 'soglia' : 'threshold'} ${_num(nZero)}) · '
             'k ${f['kV'] ?? 0} · τ² ${f['tauNoto'] == true ? (it ? 'noto' : 'known') : (it ? 'ignoto' : 'unknown')}',
            style: const TextStyle(fontSize: 12)),
        const SizedBox(height: 2),
        _riga(it ? 'contro telefono fermo' : 'vs phone still', f['dPrimoPred'], matura, it),
        _riga(it ? 'contro telefono in movimento' : 'vs phone moving', f['dPrimoPredMoto'], maturaMoto, it),

        Text('${it ? 'Criterio nuovo' : 'New criterion'}: d′ [${_num(f['nuovoDBasso'], dec: 2)} – ${_num(f['nuovoDAlto'], dec: 2)}] · '
             '${it ? 'unità' : 'units'} V ${f['nuovoUnitaV'] ?? 0} / N ${f['nuovoUnitaN'] ?? 0} · '
             '${it ? 'numerose' : 'numerous'} ${f['nuovoNumerose'] == true ? (it ? 'sì' : 'yes') : 'no'} · '
             '${it ? 'dominio' : 'domain'} ${f['nuovoDominio'] == true ? (it ? 'sì' : 'yes') : 'no'}'
             '${f['nuovoNonSo'] == true ? (it ? ' · non so' : ' · not known') : ''}',
            style: const TextStyle(fontSize: 12)),
        Text('${it ? 'Usata ora dal blocco' : 'Used by the block now'}: '
             '${f['usataDalMotore'] == true ? (it ? 'sì (criterio di prima)' : 'yes (previous criterion)') : 'no'}',
            style: const TextStyle(fontSize: 12, color: Colors.grey)),
        if (nonSepara)
          Padding(padding: const EdgeInsets.only(top: 4), child: Text(it
              ? 'Ha abbastanza dati, ma su questo telefono l\'auto e il non-auto si somigliano: d′ ${_num(f['dPrimoPred'], dec: 2)} sotto 2,15. Non decide e non serve: decidono le altre. Si ricontrolla a ogni tragitto.'
              : 'It has enough data, but on this phone car and not-car look alike: d′ ${_num(f['dPrimoPred'], dec: 2)} below 2.15. It does not decide and is not needed: the others do. Re-checked on every trip.',
            style: const TextStyle(fontSize: 12, color: Colors.grey))),
        if (!matura && !nonSepara && motivo.isNotEmpty)
          Padding(padding: const EdgeInsets.only(top: 4), child: Text(
            '${it ? 'Sta imparando' : 'Learning'}: $motivo',
            style: const TextStyle(fontSize: 12, color: Colors.grey))),
      ])));
  }

  @override
  State<ApprendimentoScreen> createState() => _ApprendimentoState();
}

class _ApprendimentoState extends State<ApprendimentoScreen> {
  Map? _m;
  Map? _st;
  bool _letto = false;

  @override
  void initState() {
    super.initState();
    Future.wait([DriveChannel.apprendimento(), DriveChannel.faseAStato()]).then((r) {
      if (mounted) setState(() { _m = r[0]; _st = r[1]; _letto = true; });
    });
  }

  @override
  Widget build(BuildContext context) {
    final it = AppSettings.language == 'it';
    return Scaffold(
      appBar: AppBar(title: Text(L.t('g_imparato')),
          backgroundColor: kEmerald, foregroundColor: Colors.white, elevation: 0),
      body: SafeArea(child: Builder(builder: (context) {
          if (!_letto) return const Center(child: CircularProgressIndicator());
          final m = _m;
          if (m == null || m['attivo'] != true) {
            return Padding(padding: const EdgeInsets.all(24), child: Text(
              it ? 'Il modello non è ancora disponibile: si carica alla prima misura.'
                 : 'The model is not available yet: it loads with the first measurement.',
              style: const TextStyle(fontSize: 15)));
          }
          final List elenco = (m['elencoContesti'] as List?) ?? const [];
          Map? principale;
          for (final c in elenco) { if (c is Map && c['principale'] == true) { principale = c; break; } }
          Map? attivoCtx;
          for (final c in elenco) { if (c is Map && c['attivo'] == true) { attivoCtx = c; break; } }
          final List famPrinc = (principale?['famiglie'] as List?) ?? ((m['famiglie'] as List?) ?? const []);
          final varianti = [for (final c in elenco) if (c is Map && c['principale'] != true) c];
          final attivoDiverso = attivoCtx != null && principale != null && attivoCtx?['id'] != principale?['id'];
          final maturo = (_st?['maturita'] as String?) == 'MATURO';
          return ListView(padding: const EdgeInsets.fromLTRB(16, 16, 16, 48), children: [

            Container(
              width: double.infinity,
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: (maturo ? kEmerald : kGold).withOpacity(0.12),
                borderRadius: BorderRadius.circular(14),
                border: Border.all(color: (maturo ? kEmerald : kGold).withOpacity(0.6), width: 1.2)),
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Text(maturo
                    ? (it ? 'Riconosce l\'auto anche senza GPS' : 'It recognises the car even without GPS')
                    : (it ? 'Sta imparando come si muove il tuo telefono in auto' : 'It is learning how your phone moves in the car'),
                    style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700)),
                const SizedBox(height: 8),
                Text(motivoMaturita(_st, it), softWrap: true, style: const TextStyle(fontSize: 14.5, height: 1.4)),
                const SizedBox(height: 8),
                Text(it ? 'Non devi fare nulla: impara da solo, sul tuo telefono.' : 'You do not need to do anything: it learns by itself, on your phone.',
                    style: const TextStyle(fontSize: 13.5, color: Colors.grey)),
              ])),
            const SizedBox(height: 14),

            Card(
              margin: EdgeInsets.zero,
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14),
                  side: BorderSide(color: Colors.grey.withOpacity(0.35), width: 1)),
              clipBehavior: Clip.antiAlias,
              child: Column(children: righeConLinee([
                Riga(titolo: L.t('esp_fase_a'), info: L.t('esp_fase_a_i')),
                for (final f in famPrinc)
                  if (ApprendimentoScreen.inListaPrincipale(Map<String, dynamic>.from(f as Map)))
                    ApprendimentoScreen._rigaFamiglia(context, Map<String, dynamic>.from(f), it),
              ]))),
            const SizedBox(height: 14),

            Card(
              margin: EdgeInsets.zero,
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14),
                  side: BorderSide(color: Colors.grey.withOpacity(0.35), width: 1)),
              clipBehavior: Clip.antiAlias,
              child: ExpansionTile(
              title: Text(it ? 'Dettagli tecnici' : 'Technical details', style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
              childrenPadding: const EdgeInsets.fromLTRB(8, 0, 8, 10),
              children: [

                if (famPrinc.any((f) => !ApprendimentoScreen.inListaPrincipale(Map<String, dynamic>.from(f as Map))))
                  Padding(padding: const EdgeInsets.only(bottom: 8), child: Column(children: [
                    Riga(titolo: L.t('esp_altre'), info: L.t('esp_altre_i')),
                    for (final f in famPrinc)
                      if (!ApprendimentoScreen.inListaPrincipale(Map<String, dynamic>.from(f as Map)))
                        ApprendimentoScreen._rigaFamiglia(context, Map<String, dynamic>.from(f), it),
                  ])),
                Text('${it ? 'Contesto principale' : 'Main context'} ${principale?['id'] ?? '—'} · '
                     '${it ? 'tragitti' : 'trips'} ${principale?['tragitti'] ?? 0}',
                    style: const TextStyle(fontSize: 13, color: Colors.grey)),
                if (attivoDiverso) Padding(padding: const EdgeInsets.only(top: 6), child: Text(it
                    ? 'Ora è attivo il contesto ${attivoCtx?['id']}: una VARIANTE (assetto diverso: supporto, mano, altra auto). '
                      'Non riparte da zero: il principale resta. Matura dopo 2 tragitti, ora ${attivoCtx?['tragitti'] ?? 0}.'
                    : 'Context ${attivoCtx?['id']} is active now: a VARIANT (different setup: holder, hand, another car). '
                      'It does not start from zero: the main one stays. It matures after 2 trips, now ${attivoCtx?['tragitti'] ?? 0}.',
                    style: const TextStyle(fontSize: 13, color: Colors.grey))),
                Padding(padding: const EdgeInsets.only(top: 8, bottom: 4), child: Row(children: [
                  Expanded(child: Text(it
                      ? 'Ogni famiglia contro due "non in auto": telefono fermo e telefono in movimento.'
                      : 'Each family against two "not in the car": phone still and phone moving.',
                      style: const TextStyle(fontSize: 13, color: Colors.grey))),
                  IconButton(icon: const Icon(Icons.info_outline, size: 20),
                    tooltip: it ? 'Simboli e numeri' : 'Symbols and numbers',
                    onPressed: () => mostraInfo(context, it ? 'Simboli e numeri' : 'Symbols and numbers', ApprendimentoScreen._testoNumeri(it))),
                ])),
                for (final f in famPrinc) ApprendimentoScreen._famiglia(context, Map<String, dynamic>.from(f as Map), it),
                if (varianti.isNotEmpty) Padding(padding: const EdgeInsets.only(top: 16, bottom: 4), child: Text(
                    it ? 'Varianti' : 'Variants',
                    style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600, color: Colors.grey))),
                for (final c in varianti)
                  Card(child: ExpansionTile(
                    title: Text('${it ? 'Contesto' : 'Context'} ${c['id']}'
                        '${c['attivo'] == true ? (it ? ' · attivo' : ' · active') : ''}'
                        '${c['inProva'] == true ? (it ? ' · in prova' : ' · on trial') : ''}',
                        style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600)),
                    subtitle: Text('${c['mature'] ?? 0} ${it ? 'decidono' : 'decide'} · ${it ? 'tragitti' : 'trips'} ${c['tragitti'] ?? 0}',
                        style: const TextStyle(fontSize: 13)),
                    children: [
                      for (final f in ((c['famiglie'] as List?) ?? const []))
                        ApprendimentoScreen._famiglia(context, Map<String, dynamic>.from(f as Map), it),
                    ])),
              ])),
          ]);
        })),
    );
  }
}
