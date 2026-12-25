package com.offtec.claudeterminal
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
class TerminalService: Service(){
 override fun onBind(i:Intent?)=null
 override fun onStartCommand(i:Intent?,f:Int,id:Int):Int {
  if(Build.VERSION.SDK_INT>=26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("terminal","Terminal",NotificationManager.IMPORTANCE_LOW))
  val pi=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val n=Notification.Builder(this,"terminal").setContentTitle("ALFORGE").setContentText("Sessão de terminal ativa — toque para abrir").setSmallIcon(android.R.drawable.ic_menu_info_details).setContentIntent(pi).build()
  if(Build.VERSION.SDK_INT>=34)startForeground(1,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
  else if(Build.VERSION.SDK_INT>=29)startForeground(1,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  else startForeground(1,n)
  return START_NOT_STICKY
 }
}
