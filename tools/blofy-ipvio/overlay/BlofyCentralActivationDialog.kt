package com.ipvio.stream

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** QR sign-in only supplies the existing form with a code. The person at the
 * TV must still press Sign in; existing signer and saved-account gates apply. */
@Composable
internal fun BlofyCentralActivationDialog(onCode:(String)->Unit,onClose:()->Unit,onExternal:((org.json.JSONObject)->Unit)?=null){
    val scope=rememberCoroutineScope()
    var session by remember{mutableStateOf<BlofyCentralConnect.Session?>(null)}
    var pending by remember{mutableStateOf(false)}
    var approved by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var finished by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    fun tr(ar:String,en:String)=if(Lang.code()=="ar")ar else en
    fun close(){
        if(finished)return
        finished=true
        onClose()
    }
    LaunchedEffect(Unit){
        var owned:BlofyCentralConnect.Session?=null
        try{
            status=tr("جاري إنشاء رمز الربط…","Creating pairing code…")
            val s=BlofyCentralConnect.create(if(onExternal!=null)"activate_v2" else "activate")
            if(s==null){status=tr("خدمة الربط غير متاحة. استخدم الدخول اليدوي.","Pairing unavailable. Use manual sign-in.");return@LaunchedEffect}
            owned=s;session=s
            status=tr("امسح الباركود أو أدخل الرقم من جوالك.","Scan the QR or enter the number on your phone.")
            var deadline=s.expiresAt
            var failures=0
            while(!finished&&SystemClock.elapsedRealtime()<deadline){
                val state=BlofyCentralConnect.status(s)
                if(state==null){
                    if(++failures>=3){status=tr("انقطع الاتصال. أعد فتح الربط.","Connection lost. Reopen pairing.");break}
                }else{
                    failures=0;pending=state.pending
                    if(state.approved&&!approved){
                        approved=true
                        deadline=SystemClock.elapsedRealtime()+120000L
                        status=tr("أدخل كود الاشتراك في الجوال.","Enter your subscription code on your phone.")
                    }
                    if(approved){
                        val command=BlofyCentralConnect.take(s)
                        if(command!=null){
                            if(command.type=="external_draft"&&onExternal!=null){
                                val draft=runCatching{org.json.JSONObject(command.value)}.getOrNull()
                                if(draft!=null){finished=true;onExternal(draft);onClose();break}
                            }
                            val code=BlofyCodeInput.normalize(command.value)
                            if(command.type=="activation_code"&&code!=null){
                                finished=true;onCode(code);onClose();break
                            }
                            status=tr("تعذر قبول الكود. أعد الربط.","Invalid code. Reopen pairing.");break
                        }
                    }
                }
                delay(2000)
            }
            if(!finished){pending=false;session=null;status=tr("انتهت جلسة الربط أو تعذر الاتصال.","Pairing expired or disconnected.")}
        }catch(e:CancellationException){throw e}
        finally{
            owned?.let{s->withContext(NonCancellable){withTimeoutOrNull(3500){BlofyCentralConnect.revoke(s)}}}
        }
    }
    Dialog(onDismissRequest={if(!busy)close()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Column(Modifier.widthIn(max=580.dp).fillMaxWidth(.9f).heightIn(max=620.dp)
            .background(Surf,RoundedCornerShape(DS.RadiusPanel)).verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("BLOFY CONNECT",color=Color.White,fontSize=DS.TextSection,raw=true)
            session?.let{s->
                if(!approved){
                    QrImage(s.qr,180.dp)
                    Text(s.code,color=Accent2,fontSize=DS.TextSection,raw=true)
                    Text("blofyplayer.com/connect/v2/",color=Muted,fontSize=DS.TextHint,raw=true)
                }
                if(pending&&!approved){
                    Text(tr("اسمح فقط لجوالك بإرسال الكود.","Approve only your own phone."),color=DS.Warning,fontSize=DS.TextBody,raw=true)
                    ListButton(tr("السماح","Approve"),Modifier.fillMaxWidth(),primary=true,center=true){
                        if(!busy){busy=true;scope.launch{try{
                            if(!BlofyCentralConnect.approve(s,true))status=tr("تعذرت الموافقة.","Approval failed.")
                        }finally{busy=false}}}
                    }
                    ListButton(tr("رفض وإلغاء","Reject and cancel"),Modifier.fillMaxWidth(),center=true){
                        if(!busy)close()
                    }
                }
            }
            Text(status,color=Muted,fontSize=DS.TextBody,raw=true)
            ListButton(tr("رجوع","Back"),Modifier.fillMaxWidth(),center=true){if(!busy)close()}
        }
    }
}
