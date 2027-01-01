package com.offtec.claudeterminal
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import com.offtec.claudeterminal.core.MaintenanceLock
import com.offtec.claudeterminal.core.ServiceBusy
class TerminalService: Service(){
 companion object{
  const val ACTION_STOP="com.offtec.claudeterminal.STOP"
  /** true desde o pedido de start (otimista) ate stopSelf/onDestroy:
   *  ACTION_STOP nunca sobe o servico a toa se ele nao estava rodando. */
  @Volatile var isRunning=false
  /** Loja ocupada (registrado pela MainActivity, captura so o ToolBusy). */
  @Volatile var storeBusyCheck:(()->Boolean)?=null
  fun busy():Boolean=ServiceBusy.busy(
   TerminalSession.current?.running()==true,TerminalSession.manualSession?.running()==true,
   TerminalSession.current?.state,TerminalSession.manualSession?.state,
   MaintenanceLock.holder(),runCatching{storeBusyCheck?.invoke()==true}.getOrDefault(false))
  fun start(ctx:Context){isRunning=true;runCatching{
   val i=Intent(ctx,TerminalService::class.java)
   if(Build.VERSION.SDK_INT>=26)ctx.startForegroundService(i) else ctx.startService(i)
  }.onFailure{isRunning=false}}
  fun stopIfIdle(ctx:Context){if(!isRunning||busy())return
   runCatching{ctx.startService(Intent(ctx,TerminalService::class.java).setAction(ACTION_STOP))}}
 }
 override fun onBind(i:Intent?)=null
 override fun onDestroy(){isRunning=false;super.onDestroy()}
 override fun onStartCommand(i:Intent?,f:Int,id:Int):Int {
  isRunning=true
  if(Build.VERSION.SDK_INT>=26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("terminal","Terminal",NotificationManager.IMPORTANCE_LOW))
  val pi=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val n=Notification.Builder(this,"terminal").setContentTitle("ALFORGE").setContentText("Sessão de terminal ativa — toque para abrir").setSmallIcon(android.R.drawable.ic_menu_info_details).setContentIntent(pi).build()
  if(Build.VERSION.SDK_INT>=34)startForeground(1,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
  else if(Build.VERSION.SDK_INT>=29)startForeground(1,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  else startForeground(1,n)
  // ACTION_STOP atrasado (ex.: stop da sessao antiga na Nova sessao, ou
  // Encerrar com Loja instalando) nao mata o servico se algo esta ativo.
  if(i?.action==ACTION_STOP&&!busy()){isRunning=false;stopSelf()}
  return START_NOT_STICKY
 }
}
