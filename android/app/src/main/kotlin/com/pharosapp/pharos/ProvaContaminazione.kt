package com.pharosapp.pharos.logic

object ProvaContaminazione {
    private var ok = 0; private var ko = 0
    private fun v(t: String, atteso: Any?, avuto: Any?) {
        if (atteso == avuto) { ok++; println("   OK    $t  (atteso=$atteso avuto=$avuto)") }
        else { ko++; println("   FAIL  $t  (atteso=$atteso avuto=$avuto)") }
    }
    private fun fin(asse: Double, snr: Double, voto: Int) = EsitoSottoFinestra(
        campioniGiro=100, campioniAcc=100, durataS=2.0,
        imbardataMedia=0.0, imbardataErr=0.001, imbardataAmp=0.0,
        omegaPerpMedia=0.0, omegaPerpAmp=0.0, dThetaRad=0.0, rettilineita=0.3,
        aLatMedia=0.0, aLatErr=0.01, aLongMedia=0.5, aLongErr=0.01,
        rollioMedio=0.0, beccheggioMedio=0.0, origineMarcia=OrigineMarcia.ACCELERAZIONE,
        votoCurva=voto, vStimataMs=Double.NaN, assettoCompatibile=true,
        imbardataCompatibile=true, zMotoNetto=Double.NaN, sigmaThetaRad=0.020,
        aMediaEst=0.4, aMediaNord=0.3, snrMoto=snr,
        assePcaEst=Math.cos(Math.toRadians(asse)), assePcaNord=Math.sin(Math.toRadians(asse)),
        rapportoPca=3.0, sigmaAsseRad=Math.toRadians(2.0), campioniAsse=1000,
        zTachimetroEpisodio=Double.NaN, frazioneAssetto=Double.NaN,

        dVLongFinestra=0.5*2.0, dVPcaFinestra=0.4*2.0, dVErrFinestra=0.05*2.0)

    fun esegui() {
        println("\n=== PROVA DELLA CONTAMINAZIONE — il guasto del 28/8 ===")
        val m = MotoreDecisione(); val r = kotlin.random.Random(7)
        var t = 0L; var a = 20.0

        repeat(300) { i ->
            a = (a + r.nextDouble(-1.0, 1.0)).mod(180.0)
            m.osserva(fin(a, if (i % 2 == 0) 4.0 else 1.0, 0), 6.0, Double.NaN, t)
            t += 2000L
        }
        val dopoManeggio = m.osserva(fin(a, 4.0, 0), 6.0, Double.NaN, t); t += 2000L
        println("   maneggio: cont=${"%.2f".format(dopoManeggio.continuita.z)} " +
                "[${dopoManeggio.continuita.nota}] stato=${dopoManeggio.stato}")

        repeat(60) { m.osserva(null, 1.1, Double.NaN, t); t += 2000L }
        val dopoRiposo = m.osserva(null, 1.1, Double.NaN, t); t += 2000L
        v("il riposo chiude l'episodio", false, dopoRiposo.episodioAperto)
        v("e l'evidenza di continuita' e' morta con lui",
            "coppie: 0", dopoRiposo.continuita.nota)

        repeat(120) { i ->
            a = (a + r.nextDouble(0.0, 180.0)).mod(180.0)
            m.osserva(fin(a, if (r.nextDouble() < 0.094) 4.0 else 1.0, 0), 6.0, Double.NaN, t)
            t += 2000L
        }
        val aPiedi = m.osserva(fin(a, 4.0, 0), 6.0, Double.NaN, t)
        println("   a piedi : cont=${"%.2f".format(aPiedi.continuita.z)} " +
                "[${aPiedi.continuita.nota}] mov=${"%.2f".format(aPiedi.movimento.z)} " +
                "stato=${aPiedi.stato}")
        v("CAMMINANDO NON SI BLOCCA", false, aPiedi.bloccaSocial)
        v("il cancello di continuita' resta chiuso", false, aPiedi.corpoContinuo)

        v("dVPca e' misurata", true, aPiedi.dVPcaEpisodio.isFinite())
        v("con il suo errore", true, aPiedi.dVErrEpisodio.isFinite())

        println(if (ko == 0) "\n>>> ProvaContaminazione: $ok passati, 0 falliti"
                else "\n>>> ProvaContaminazione: $ok passati, $ko FALLITI")
        if (ko > 0) throw AssertionError("ProvaContaminazione: $ko falliti")
    }
}
fun main() = ProvaContaminazione.esegui()
