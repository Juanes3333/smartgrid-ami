package co.edu.icesi.smartgrid.operational;
import java.sql.*;
final class IdempotencyGuard {
 static boolean claim(Connection c,DatagramValidator.Message m)throws SQLException{
  try(var s=c.prepareStatement("INSERT INTO processed_messages(id,payload,kind) VALUES (?,?,?) ON CONFLICT DO NOTHING")){s.setString(1,m.id());s.setString(2,m.payload());s.setString(3,m.kind());if(s.executeUpdate()==1)return true;}
  try(var q=c.prepareStatement("SELECT payload,kind FROM processed_messages WHERE id=?")){q.setString(1,m.id());try(var r=q.executeQuery()){if(!r.next()||!m.payload().equals(r.getString(1))||!m.kind().equals(r.getString(2)))throw new IllegalArgumentException("id reused");}}return false;
 }
}
